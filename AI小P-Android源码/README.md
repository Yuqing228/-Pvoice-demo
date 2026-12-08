# AI小P · Android 原生源码

1. 在 Android Studio 新建 **Empty Activity**（Jetpack Compose），包名填 `com.example.xiaop`，Minimum SDK 选择 API 26 或更高。
2. 将包内的 `app/src/main/` 文件按路径复制到项目，替换同名 `MainActivity.kt` 与 `AndroidManifest.xml`，并保留模板的 Gradle 文件和 Compose Material 3 依赖。
3. 在安卓真机运行。第一次按住录音时允许麦克风权限，再按住开始说话。转写使用设备的系统语音识别服务，能力和所需网络因手机而异。

页面使用 Compose 的 dp 布局、系统栏和键盘内边距。录音态使用底部柔边光晕，音量控制波形与光晕。向上滑动约 60dp 切换取消态。松手后提交识别文字，取消态松手丢弃此次语音。
