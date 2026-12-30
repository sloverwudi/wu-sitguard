# 坐姿监控 SitGuard

一个纯本地的安卓坐姿监控 App：用手机摄像头 + MediaPipe 骨骼识别持续观察上半身姿态，偏离你自己校准的「好坐姿」并持续超时后，用 **响铃 + 震动 + 屏幕横幅** 提醒；结束监控后生成本次统计报告（评分、时间线、问题分布、改进建议），可保存为长图。全程本地处理，不保存、不上传任何画面。

> 姊妹项目（跑姿分析）：https://github.com/sloverwudi/wu-runform

## 功能

- **单摄像头骨骼识别**：CameraX 预览 + MediaPipe PoseLandmarker（LIVE_STREAM，33 点，本地 CPU 推理），实时骨架叠加，前置镜头自动镜像。
- **个人基线校准**：以舒服的好坐姿坐稳 3 秒，取各几何量中位数作为基线（肩宽、躯干长度、鼻-肩高度、肩线倾角、眼线倾角、躯干侧倾）。基线保存在本机，可随时「重校准」。
- **四类坐姿问题**（相对基线判定）：

  | 问题 | 判定条件（相对校准基线） |
  | --- | --- |
  | 低头 / 含胸 | 鼻-肩高度下降 > 20%，或肩-髋躯干长度缩短 > 14% |
  | 前倾 / 离屏过近 | 肩宽变宽 > 14% |
  | 侧倾 / 高低肩 | 肩线倾角变化 > 5°，或躯干侧倾变化 > 8° |
  | 歪头 | 眼线倾角变化 > 10° |

- **去抖与冷却**：问题需持续 0.7 s 才计入，消失 0.9 s 才清；偏离保持超过等待时长（5 / 10 / 20 秒可选，默认 10 秒）才提醒；两次提醒间隔至少 25 秒；连续 1 秒识别不到人即复位并记为离屏。
- **提醒方式**：系统闹钟铃声循环（可在右上角关闭）+ 重复震动 + 屏幕红色横幅提示纠正动作；单次响铃最长 8 秒。
- **即时 HUD**：当前状态（良好 / 低头 / 前倾 / 侧倾 / 歪头 / 离屏）、已监控时长、距离提醒倒计时、提醒次数。
- **会话报告**：综合评分（良好时间占比）、等级、良好/不良/离屏时长、全程时间线、各问题占比、针对性改进建议；可一键保存报告长图到相册 `Pictures/SitGuard/`。
- 前后摄像头可切换；竖屏锁定；界面为深色主题。

## 使用

1. 把手机放在屏幕旁或桌面上，让前置镜头正对上半身（头到腰入框）。
2. 以舒服的好坐姿坐好，点「校准好坐姿（保持 3 秒）」。
3. 点「开始监控」。偏离好坐姿并保持超过等待时长后会响铃 + 震动 + 横幅提醒；坐直后自动停止。
4. 点「结束并查看报告」。换椅子/桌子/机位后点「重校准」。

> 本应用为单摄像头 2D 估算，仅供习惯提醒参考，非医疗诊断。

## 构建

环境：JDK 17、Android SDK（platform 34、build-tools）、Gradle 8.7（AGP 8.5.2）。工程路径请保持纯 ASCII。

```powershell
# Windows 一键构建（自动下载姿态模型、生成 local.properties、编译 release 包）
.\build-apk.ps1
```

或手动：

```powershell
$env:JAVA_HOME   = '<jdk17>'
$env:ANDROID_HOME = '<android-sdk>'
# 先准备模型：app\src\main\assets\pose_landmarker_full.task
# https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/latest/pose_landmarker_full.task
gradle assembleRelease --no-daemon
```

说明：

- 姿态模型 `pose_landmarker_full.task`（约 9.4 MB）是二进制资产，仓库不收录，`build-apk.ps1` 会在缺失时自动下载到 `app/src/main/assets/`。
- `release` 包使用 debug 签名（自用装机），在 Android 16+ 上不会触发 16 KB 对齐兼容性提示。
- `app/build.gradle.kts` 依赖：CameraX 1.3.4（core / camera2 / lifecycle / view）、`com.google.mediapipe:tasks-vision:0.10.26.1`。

## 引擎自测（纯 JVM，不需要手机）

```powershell
javac -encoding UTF-8 -d tools\classes app\src\main\java\com\wu\sitguard\PoseFrame.java `
  app\src\main\java\com\wu\sitguard\SessionReport.java `
  app\src\main\java\com\wu\sitguard\PostureEngine.java tools\PostureSelfTest.java
java -cp tools\classes com.wu.sitguard.PostureSelfTest
```

覆盖：几何量量测、基线校准（中位数与无效判定）、四类问题阈值判定、轻微偏差不误报、低置信度拒绝、持续超时提醒与冷却、离屏复位、报告评分/建议/免责声明、监控时间过短报错。

## 目录结构

```
app/src/main/java/com/wu/sitguard/
  PostureEngine.java     纯 Java 姿态分析引擎：量测、基线校准、分类、时间跟踪、提醒、报告生成
  PoseFrame.java         单帧 33 点姿态数据
  SessionReport.java     单次会话报告数据
  PoseTracker.java       MediaPipe PoseLandmarker 封装（LIVE_STREAM）
  MainActivity.java      相机预览、骨架叠加、校准/监控/提醒主流程
  ReportActivity.java    报告页 + 保存长图到相册
  SkeletonOverlayView.java  实时骨架叠加（支持镜像与告警变色）
  TimelineBarView.java / IssueBarView.java / ScoreRingView.java  报告图表视图
  StageLayout.java / Ui.java / ReportBus.java  舞台布局、UI 工具、页面间数据传递
tools/PostureSelfTest.java   JVM 引擎自测
build-apk.ps1                一键构建脚本
```

## 许可

MIT License，见 [LICENSE](LICENSE)。姿态识别使用 Google MediaPipe（Apache-2.0）。
