package com.doubao.universalai;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 把 AI 输出里的多文件代码切成一个工程 zip */
public class ProjectWriter {

    /** 识别 ```lang 文件名``` / === 文件: xxx === / --- xxx --- 这几种写法 */
    public static Map<String, String> parseFiles(String md) {
        Map<String, String> files = new LinkedHashMap<String, String>();
        String[] lines = md.split("\n");
        String curPath = null;
        StringBuilder buf = new StringBuilder();
        boolean inCode = false;

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();

            if (trimmed.startsWith("```")) {
                if (!inCode) {
                    // 开代码块：从围栏里找文件名
                    String info = trimmed.substring(3).trim();
                    String path = pickPath(info);
                    inCode = true;
                    if (path != null) {
                        curPath = path;
                        buf.setLength(0);
                    } else {
                        curPath = null;
                    }
                } else {
                    inCode = false;
                    if (curPath != null) {
                        files.put(curPath, buf.toString());
                        curPath = null;
                    }
                }
                continue;
            }

            if (inCode) {
                if (curPath != null) buf.append(line).append('\n');
                continue;
            }

            String path = pickPath(trimmed);
            if (path != null && !trimmed.startsWith("```")) {
                // 形如 ### src/Main.java / 文件: app/build.sh
                curPath = path;
                buf.setLength(0);
                // 立刻开始收集，直到遇到代码围栏或下一个文件名
                int j = i + 1;
                boolean grabbed = false;
                while (j < lines.length) {
                    String t = lines[j].trim();
                    if (t.startsWith("```")) { grabbed = true; break; }
                    String p2 = pickPath(t);
                    if (p2 != null && !p2.equals(path)) break;
                    buf.append(lines[j]).append('\n');
                    j++;
                }
                if (grabbed) {
                    inCode = true;
                    i = j;
                } else {
                    if (buf.length() > 0) files.put(path, buf.toString());
                    curPath = null;
                    buf.setLength(0);
                    i = j - 1;
                }
            }
        }
        return files;
    }

    /** 从一行文本里抽出“像文件路径”的片段 */
    private static String pickPath(String s) {
        if (s == null) return null;
        String t = s.replace("`", "").replace("*", "").trim();
        if (t.isEmpty()) return null;
        // 直接就是路径
        if (looksLikePath(t)) return t;
        // 文件: xxx  /  path=xxx  /  title=xxx
        String[] keys = {"文件:", "文件：", "path=", "file=", "title=", "文件名:", "文件名："};
        for (String k : keys) {
            int idx = t.toLowerCase().indexOf(k.toLowerCase());
            if (idx >= 0) {
                String v = t.substring(idx + k.length()).trim();
                if (v.startsWith("=")) v = v.substring(1).trim();
                v = v.replaceAll("^[\"'`]|[\"'`]$", "").trim();
                int sp = v.indexOf(' ');
                if (sp > 0) v = v.substring(0, sp);
                if (looksLikePath(v)) return v;
            }
        }
        // 扫行内 token：任意一个以代码扩展名结尾的片段也认
        String[] toks = t.split("[\\s，,、（）()：:]+");
        for (String tok : toks) {
            String cand = tok.replaceAll("^[\"'`]|[\"'`]$", "");
            if (looksLikePath(cand) && cand.length() > 4) return cand;
        }
        return null;
    }

    private static boolean looksLikePath(String s) {
        if (s == null || s.length() < 3 || s.length() > 120) return false;
        if (s.contains(" ")) return false;
        if (!s.contains(".")) return false;
        String[] ok = {".java", ".kt", ".xml", ".gradle", ".json", ".sh", ".py", ".js", ".ts",
                ".html", ".css", ".md", ".txt", ".yml", ".yaml", ".properties", ".php", ".go",
                ".c", ".cpp", ".h", ".rs", ".sql", ".bat"};
        String lower = s.toLowerCase();
        for (String e : ok) if (lower.endsWith(e)) return true;
        return false;
    }


    /** 补齐编译所需的脚手架：Gradle 工程、清单、CI、签名脚本 */
    public static void scaffold(Map<String, String> files, String appName) {
        String safe = appName == null || appName.trim().isEmpty() ? "MyApp" : appName.trim();
        String pkg = "com.example." + safe.replaceAll("[^A-Za-z0-9]", "").toLowerCase();
        if (pkg.endsWith(".")) pkg = "com.example.app";

        boolean hasGradle = false, hasManifest = false;
        for (String k : files.keySet()) {
            String low = k.toLowerCase();
            if (low.endsWith("build.gradle") || low.endsWith("build.gradle.kts")) hasGradle = true;
            if (low.endsWith("androidmanifest.xml")) hasManifest = true;
        }

        // 把散落的 .java 归位到 app/src/main/java/<包路径>/ 并对齐 package 声明
        String pkgDir = "app/src/main/java/" + pkg.replace('.', '/') + "/";
        java.util.List<String> moveKeys = new ArrayList<String>();
        for (String k : files.keySet()) {
            if (k.toLowerCase().endsWith(".java") && !k.startsWith("app/src/main/java/")) {
                moveKeys.add(k);
            }
        }
        for (String k : moveKeys) {
            String content = files.remove(k);
            String base = k.substring(k.lastIndexOf('/') + 1);
            content = content.replaceFirst("(?m)^\\s*package\\s+[A-Za-z0-9_.]+\\s*;",
                    "package " + pkg + ";");
            if (!content.trim().startsWith("package")) {
                content = "package " + pkg + ";\n\n" + content;
            }
            files.put(pkgDir + base, content);
        }

        if (!hasGradle) {
            files.put("settings.gradle", "pluginManagement {\n"
                    + "    repositories { google(); mavenCentral(); gradlePluginPortal() }\n"
                    + "}\n"
                    + "dependencyResolutionManagement {\n"
                    + "    repositories { google(); mavenCentral() }\n"
                    + "}\n"
                    + "rootProject.name = \"" + safe + "\"\n"
                    + "include ':app'\n");

            files.put("build.gradle", "plugins {\n"
                    + "    id 'com.android.application' version '8.5.2' apply false\n"
                    + "}\n");

            files.put("app/build.gradle", "plugins { id 'com.android.application' }\n\n"
                    + "android {\n"
                    + "    namespace '" + pkg + "'\n"
                    + "    compileSdk 34\n"
                    + "    defaultConfig {\n"
                    + "        applicationId '" + pkg + "'\n"
                    + "        minSdk 24\n"
                    + "        targetSdk 34\n"
                    + "        versionCode 1\n"
                    + "        versionName '1.0.0'\n"
                    + "    }\n"
                    + "    compileOptions {\n"
                    + "        sourceCompatibility JavaVersion.VERSION_17\n"
                    + "        targetCompatibility JavaVersion.VERSION_17\n"
                    + "    }\n"
                    + "    signingConfigs {\n"
                    + "        release {\n"
                    + "            storeFile file('../keystore.jks')\n"
                    + "            storePassword 'doubao123'\n"
                    + "            keyAlias 'universalai'\n"
                    + "            keyPassword 'doubao123'\n"
                    + "        }\n"
                    + "    }\n"
                    + "    buildTypes {\n"
                    + "        release {\n"
                    + "            minifyEnabled false\n"
                    + "            signingConfig signingConfigs.release\n"
                    + "        }\n"
                    + "    }\n"
                    + "}\n");
        }

        if (!hasManifest) {
            files.put("app/src/main/AndroidManifest.xml",
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
                    + "    <uses-permission android:name=\"android.permission.INTERNET\"/>\n"
                    + "    <application android:label=\"" + safe + "\" android:allowBackup=\"true\">\n"
                    + "        <activity android:name=\".MainActivity\" android:exported=\"true\">\n"
                    + "            <intent-filter>\n"
                    + "                <action android:name=\"android.intent.action.MAIN\"/>\n"
                    + "                <category android:name=\"android.intent.category.LAUNCHER\"/>\n"
                    + "            </intent-filter>\n"
                    + "        </activity>\n"
                    + "    </application>\n"
                    + "</manifest>\n");
        }

        files.put("gradle.properties",
                "android.useAndroidX=true\norg.gradle.jvmargs=-Xmx2048m\n");

        files.put(".github/workflows/build.yml",
                "name: Build APK\n"
                + "on: [push, workflow_dispatch]\n"
                + "jobs:\n"
                + "  build:\n"
                + "    runs-on: ubuntu-latest\n"
                + "    steps:\n"
                + "      - uses: actions/checkout@v4\n"
                + "      - uses: actions/setup-java@v4\n"
                + "        with:\n"
                + "          distribution: temurin\n"
                + "          java-version: '17'\n"
                + "      - name: Build release\n"
                + "        run: chmod +x gradlew 2>/dev/null || true; gradle assembleRelease --no-daemon\n"
                + "      - uses: actions/upload-artifact@v4\n"
                + "        with:\n"
                + "          name: apk\n"
                + "          path: app/build/outputs/apk/release/*.apk\n");

        files.put("build_no_gradle.sh",
                "# 无 Gradle 时用 aapt2 + javac + d8 + apksigner 打包（需本机已装 Android SDK / JDK17）\n"
                + "# 用法: bash build_no_gradle.sh\n"
                + "set -e\n"
                + "SDK=${ANDROID_HOME:-$HOME/Android/Sdk}\n"
                + "BT=$SDK/build-tools/34.0.0\n"
                + "AJ=$SDK/platforms/android-34/android.jar\n"
                + "rm -rf out && mkdir -p out/res out/classes out/dex\n"
                + "$BT/aapt2 compile --dir app/src/main/res -o out/res.zip || true\n"
                + "$BT/aapt2 link -o out/base.apk -I $AJ --manifest app/src/main/AndroidManifest.xml \\\n"
                + "  -A app/src/main/assets --java out/gen -R out/res.zip \\\n"
                + "  --min-sdk-version 24 --target-sdk-version 34 --auto-add-overlay || true\n"
                + "find app/src/main/java -name '*.java' > out/src.txt\n"
                + "javac -source 17 -target 17 -bootclasspath $AJ -d out/classes @out/src.txt\n"
                + "$BT/d8 --lib $AJ --release --output out/dex $(find out/classes -name '*.class')\n"
                + "cd out && cp base.apk unsigned.apk && zip -q unsigned.apk classes.dex && cd ..\n"
                + "$BT/zipalign -f 4 out/unsigned.apk out/aligned.apk\n"
                + "$BT/apksigner sign --ks keystore.jks --ks-pass pass:doubao123 \\\n"
                + "  --ks-key-alias universalai --key-pass pass:doubao123 \\\n"
                + "  --out app-release.apk out/aligned.apk\n"
                + "echo 'APK -> app-release.apk'\n");

        files.put("签名说明.txt",
                "keystore.jks 已随包附带\n"
                + "  storePassword : doubao123\n"
                + "  keyAlias      : universalai\n"
                + "  keyPassword   : doubao123\n"
                + "正式发布务必换掉这套密码和自己的证书。\n");
    }

    public static void zip(Map<String, String> files,
                           Map<String, byte[]> binaries, OutputStream out) throws Exception {
        ZipOutputStream zos = new ZipOutputStream(out);
        for (Map.Entry<String, String> e : files.entrySet()) {
            String path = e.getKey().replaceAll("^/", "").replace("..", "");
            if (path.isEmpty()) continue;
            zos.putNextEntry(new ZipEntry(path));
            zos.write(e.getValue().getBytes("UTF-8"));
            zos.closeEntry();
        }
        if (binaries != null) {
            for (Map.Entry<String, byte[]> e : binaries.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }
        zos.finish();
        zos.flush();
    }
}
