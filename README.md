# CrawlingReader

适用于 Android 9 及以上的本地文档阅读器。[下载最新签名 APK](https://github.com/allan888/CrawlingReader/releases/latest/download/CrawlingReader.apk)

在首页点「新建文件」，选择格式，在系统文件选择器里填写文件名（保留后缀）并选择保存位置。创建后会直接进入编辑页。支持 TXT、Markdown、CONF 等 40 种文本扩展名，以及 DOCX、XLSX 和 PPTX。空白工作簿从 A1 开始，可用「定位单元格」填写其他位置。新演示文稿包含一张带标题和正文文本框的幻灯片。退出编辑时放弃修改仍会保留已创建的空白文件。

在首页点「选择文件」，或在文件管理器的「打开方式」里选择 CrawlingReader。即使文件管理器传入空的 MIME 类型，只要 content URI 路径保留 .conf、.log、.ini、.md 等受支持的扩展名，系统也可列出 CrawlingReader。若管理器同时隐藏扩展名和类型，请从应用内选择文件。

- TXT、CONF、LOG、JSON、XML 和其他纯文本支持查找、调整字号和夜间阅读。优先读取 UTF-8 和带 BOM 的 UTF-16，其他文本尝试 GB18030。
- MD 支持标题、列表、代码块和表格，可切换预览和源码。禁用脚本、外部资源和网页跳转。
- PDF 支持双指缩放、翻页和点击页码跳转。页面保留原色，暂不支持需要密码的文档。
- 打开 Office 文件后点底部「编辑」。DOCX 可修改正文和表格文字、追加段落，PPTX 可按幻灯片修改文字，XLSX 可切换工作表、按地址定位和填写单元格。用等号开头输入公式，英文单引号开头强制保存为文本。公式结果需用表格软件重算。
- 有写入权限时可保存原文件，也可另存副本。旧版 DOC、PPT、XLS 在本地转换后仅另存为 DOCX、PPTX、XLSX，保留原件。转换可能丢失图片、样式、宏、动画和部分复杂内容，请核对副本。
- 编辑范围为文字和单元格内容，暂不提供排版、绘图或对象编辑。Office 文件上限 48 MiB，Open XML 解压总量上限 128 MiB。暂不支持加密文件。复杂排版、动画、图表和公式结果可能与桌面 Office 有差异。
- Office 预览使用 [Flyfish File Viewer](https://github.com/flyfish-dev/file-viewer) 3.4.3 和本地 WebView，在应用内提供所需脚本与工作线程，禁用外部网络、文件访问与内容 URI 访问。依赖许可随 APK 保存在 assets/office/THIRD_PARTY_NOTICES.txt。
- 文本上限 8 MiB，PDF 上限 256 MiB。文档在设备上处理。大文件和复杂 Markdown 可能占用较多内存。

## 编辑和默认打开

点「编辑」修改 TXT、Markdown 源码、CONF 等文本，点「保存」写回原文件。若文件管理器只授权读取，请在系统选择器中重新选择原文件授权，或使用「另存为」。保存前会检查源文件是否变化，写入后会重新读取核对。PDF 只支持阅读。

阅读页的返回键会直接关闭当前文档并退出此页面。编辑时如有未保存的修改，可选择保存、放弃或继续编辑。

首页「设置默认打开」可选择单个类型或依次设置全部类型。应用使用空白示例调起系统选择框，不发送个人文档。请选 CrawlingReader 并点「始终」。Android 按类型及匹配的应用列表决定是否使用默认设置，部分文件管理器会强制显示自己的选择菜单。若已有其他默认应用，请先在该应用的系统设置中清除默认选项。

## 更新

启动时每 24 小时最多自动检查一次，也可从首页手动检查。检查仅连接 GitHub Releases。确认下载后，应用验证包名、版本号和签名，再打开系统安装界面。首次安装更新可能需要允许此来源安装应用。

## 构建与发布

使用 JDK 21、Android SDK 36 和 Node.js 22.13+（含 npm）。运行 `./gradlew testDebugUnitTest assembleDebug` 构建独立包名的调试版。Gradle 根据 office/package-lock.json 安装并打包预览组件。调试版无法通过正式版签名验证。

推送到 main 或在 Actions 手动运行 Android 工作流时，先执行测试并构建未签名 APK，再由独立任务使用 apksigner 签名并校验，最后发布 v1.0.N、CrawlingReader.apk 和 SHA256SUMS。N 为工作流运行编号，请保留该工作流的编号连续性。

仓库 Secrets 中的 READER_KEYSTORE 为 Base64 编码的 PKCS12 文件，别名 reader，READER_PASSWORD 为密码。请妥善保存原始密钥，切勿提交至 Git。发布证书 SHA-256 指纹为 `78550ebc2fff0a4fc3f1bc23dff88ec74a337c77d5a8f4d77de32eb0f0cdffb0`。
