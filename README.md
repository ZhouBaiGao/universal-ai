# 万能 AI（Universal AI）

一个在自己手机上跑的 AI 助手 App：自带聊天、语音连续对话、看图、读文件、导出文档、导出工程。全部用免费模型 API 驱动，不订阅、不付月费。

- 包名：`com.doubao.universalai`
- 最低版本：Android 7.0（minSdk 24）
- 目标版本：Android 13（targetSdk 33）
- 体积：约 200 KB（纯 Java，无第三方运行时依赖）

## 功能

| 模块 | 说明 |
|---|---|
| 聊天 | 9 种对话模式（通用、写作、代码、翻译、总结、解题、灵感、翻译润色、自由），可增删自定义模式 |
| 语音 | 语音输入 + 回答朗读 + 连续对话循环（听→答→读→再听，可随时打断） |
| 看图 | 双通道：文字走智谱 GLM，图片走硅基流动视觉模型 |
| 读文件 | txt / md / html / log、docx / xlsx / pptx、pdf（含 FlateDecode + ToUnicode 中文）、rtf、epub、旧版 .doc/.xls（UTF-16 启发式）、apk（二进制 Manifest + DEX 字符串）、.so（字符串扫描） |
| 知识库 | 本地导入 txt 建索引，2-gram 关键词检索后拼进上下文 |
| 导出文档 | Word(.docx) / Excel(.xlsx) / PPT(.pptx) / TXT / Markdown / HTML，手写 OOXML，不依赖 Office |
| 导出工程 | 把 AI 输出的多文件代码打包成可编译工程 zip，自动补齐 Gradle 骨架、Manifest、GitHub Actions、`build_no_gradle.sh`、签名证书 |
| 插件 | 自定义快捷指令，一键插进输入框 |

## 免费模型怎么配

打开 App → 右上角设置 → 点对应服务商的「一键填充」，再填自己的 API Key。

| 服务商 | Base URL | 对话模型 | 备注 |
|---|---|---|---|
| 智谱 | `https://open.bigmodel.cn/api/paas/v4` | `glm-4.7-flash` | 免费、200K 上下文、OpenAI 兼容；绘图 `cogview-3-flash` |
| 硅基流动 | `https://api.siliconflow.cn/v1` | `Qwen/Qwen3-8B` | 部分小模型免费；看图 `THUDM/GLM-4.1V-9B-Thinking` |
| DeepSeek | `https://api.deepseek.com/v1` | `deepseek-chat` | 便宜，非免费 |
| 魔搭 | `https://api-inference.modelscope.cn/v1` | 自选 | 每日赠送额度 |

地址拼接逻辑在 `ApiClient.endpoint()`：以 `/chat/completions` 结尾原样用；匹配 `.*/v\d+$` 直接拼；其余补 `/v1`。

## 编译

不依赖 Gradle，`build.sh` 六步走完：

```bash
# 需要 JDK 17 + Android SDK build-tools 34 + platform android-34
./build.sh
```

脚本流程：`aapt2 compile` → `aapt2 link`（含 `-A app/assets`）→ `javac` → `d8` → `zip + zipalign` → `apksigner`。

也可以用 Android Studio 打开（需自行补 `build.gradle`），或者用仓库里的 GitHub Actions 直接出 APK。

签名：仓库不含私钥。自己生成一个：

```bash
keytool -genkeypair -keystore keystore.jks -alias universalai \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass 你的密码 -keypass 你的密码 -dname "CN=yourname"
```

## 目录

```
app/src/com/doubao/universalai/
├── MainActivity.java      # 全部界面 + 语音循环 + 附件 + 导出
├── SettingsActivity.java  # 接口配置、服务商预设、插件管理
├── ApiClient.java         # HTTP + SSE 流式 + 多模态
├── Prefs.java             # SharedPreferences 封装
├── PluginStore.java
├── KnowledgeStore.java    # 本地知识库 + 2-gram 检索
├── KnowledgeActivity.java
├── FileTextExtractor.java # 文档读取
├── FileDocReader.java     # 自研 PDF / RTF / EPUB / 老 Office 解析
├── ApkInspector.java      # APK 二进制清单 + DEX 字符串
├── OfficeWriter.java      # 手写 docx / xlsx
├── ProjectWriter.java     # 多文件切分 + 工程脚手架
├── PptxWriter.java        # 模板法生成 pptx
└── Ui.java                # dp / 圆角 / 颜色工具
```

## 说明

- 不联网就不能用（模型在云端）。
- 导出的 docx/xlsx/pptx 用 python-docx、openpyxl、python-pptx 做过真解析校验。
- 不提供 PDF 导出：中文 PDF 要嵌字体，体积和实现成本不划算，建议先导出 docx 再用 WPS 另存。
