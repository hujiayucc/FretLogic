# HiFi 输出验收

在设置中打开「音频质量 · HiFi」。采样率和位深用于合成，导出 WAV 时可单独修改。最高可选 768 kHz。立体声 768 kHz、32 位 WAV 每分钟约 369 MB，超过 RIFF 容量时使用 RF64。WAV 自动档选用 48 kHz、24 位。32 位整数与 32 位浮点分别编码。MP3 仍为 48 kHz、192 kbps。高采样率不能恢复录音素材中没有的频率成分。

系统输出显示 AudioTrack 接收的格式，Android 仍可能混音或重采样。选择 USB 独占后，每次连接都需要用户主动选择设备。重启只恢复输出偏好。断开时停止播放，切换回系统输出需手动确认。双轨练习使用系统输出。

## 离线检查

在 Linux 上使用 JDK 17、clang++、libusb 运行库、FFmpeg 和 Python 3。

```bash
./gradlew :core:audio:testDebugUnitTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
python3 -B scripts/verify_i18n.py
python3 -B scripts/verify_audio.py
bash scripts/verify_hifi.sh
```

USB 模拟检查覆盖传输长度、环形缓冲回绕、不同总线速率的时钟反馈、欠载停播。音频检查覆盖已知音符的音高、衰减、峰值、左右声道、时长以及 APK 内两个新增原生库的 ELF 对齐。

## 真机短测

安装与架构匹配的应用和测试 APK 后，使用以下命令。播放测试会发声，请先调低音量。

```bash
adb shell am instrument -w -e class com.hujiayucc.fretlogic.HiFiSettingsUiTest,com.hujiayucc.fretlogic.HiFiDeviceTest,com.hujiayucc.fretlogic.HiFiExportTest,com.hujiayucc.fretlogic.ScoreProjectExportUiTest#mp3BetweenWavAndJsonExportsPlayableStereoAudio,com.hujiayucc.fretlogic.ScorePlaybackTest#ultraQualityPlaysDenseScoreThroughAudioTrack com.hujiayucc.fretlogic.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s HiFiCheck:I ScorePlaybackTest:I
```

本轮手机 API 37。48 kHz 和 192 kHz 的 16、24、32 位整数和 32 位浮点系统流均可打开并推进播放时钟。384 kHz 和 768 kHz 的四种格式均被系统拒绝。192 kHz 24 位短曲谱和 96 kHz 密集曲谱均为零欠载。384 kHz 和 768 kHz 的 32 位 WAV 均已通过手机文件导出检查。FFmpeg 确认 768 kHz 测试文件为双声道、时长 1.25 秒，左右声道的 D4 音高偏差均在 2 音分以内。

## Android 系统音乐会话与音乐岛

在「音频质量 · HiFi」选择系统输出。曲谱、和弦进行、本地文件和双轨练习通过 MediaSession 发布音乐状态，MediaStyle 通知使用相同的会话令牌、应用封面、播放类别、停止按钮和返回应用入口，不显示文件路径。系统暂停、停止指令沿用工作台的停止逻辑，继续播放需回到应用操作。单次拨弦、导出和 USB 独占不创建系统音乐通知。

「后台播放」默认关闭。开启后，普通曲谱、和弦进行和本地文件使用 mediaPlayback 前台服务，退到桌面或锁屏后可以继续播放。双轨练习、选段练习、短试听和 USB 独占仍限前台。移除任务、停止播放或自然播完后应释放后台服务、会话和通知。若系统拒绝启动后台服务，本次进程回到前台播放方式。媒体通知不指定蓝牙编码，也不保证 Wi-Fi 无损传输。

[小米超级岛开发指南](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2131)将媒体播放列为接入系统媒体通知后自动上岛的场景，具体接口见[媒体通知适配说明](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2161)。其他 Android 系统使用相同的[系统媒体控制接口](https://developer.android.com/media/implement/surfaces/mobile)。ColorOS 流体云、OriginOS 原子岛、MagicOS 灵动胶囊等需分别验收。系统只展示媒体卡片时，记录为卡片通过、岛未确认。

### 短测

手机解锁，选择系统输出。测试临时切换后台播放偏好，使用静音 PCM，结束后恢复偏好。检查通知唯一性、封面和令牌、系统控制器、前台本地 WAV、回到桌面继续播放，以及从通知停止后清理服务。需要观察实际展示时，第二条命令会延长桌面停留时间。

```bash
p=com.hujiayucc.fretlogic
adb shell am instrument -w -e class "$p.SystemMusicSessionTest" "$p.test/androidx.test.runner.AndroidJUnitRunner"
adb shell am instrument -w -e inspectIsland true -e class "$p.SystemMusicSessionTest#backgroundMusicSurvivesHomeAndStopsFromCard" "$p.test/androidx.test.runner.AndroidJUnitRunner"
```

小米澎湃 OS 4.0.8.0（API 37）实测，应用前台收到 AppExpanded 状态。开启后台播放后，96 kHz / 24 位静音 WAV 退到桌面继续播放，系统将本应用的媒体通知加入超级岛，StatusBarIslandController 报告 islandShowing=true。通过通知停止后，系统移除对应音乐岛，islandShowing=false，后台服务退出。检查其他机型时还需核对通知设置及系统音乐岛开关，观察实际显示、点按返回应用、锁屏、摘下耳机和手动移除任务后的行为。

## 无线音频短测

在「系统输出」下查看「无线音频」。已连接设备来自 Android 的可用输出列表。播放时根据当前 AudioTrack 显示正在输出的设备，停止后清除当前路由。Android 16 及以上可显示同时输出的多个设备。页面只列出系统提供的名称和连接类型，不推断耳机的编码、码率或传输精度。

- 标准为 44.1 kHz / 16 位，高品质为 48 kHz / 24 位，Hi-Res Wireless 为 96 kHz / 24 位。后两档需要 Android 12 或更高版本。预设同时修改全局合成采样率和位深，并影响 WAV 导出初始值。手动选择和自动档仍然可用。
- 打开「蓝牙设置」，在耳机详情中检查高清音频开关和系统报告的编码。手机和耳机共同决定无线传输格式。系统接受高采样率 PCM 不代表耳机收到相同格式或无损音频。
- 实机验收时先解锁手机，连接耳机并设为媒体输出。运行下列短测，核对日志中三个预设的路由。测试只写入静音 PCM。若日志显示 SPEAKER，说明只验证了手机音频流，尚未验证无线传输。

```bash
p=com.hujiayucc.fretlogic
adb shell am instrument -w -e class "$p.HiFiDeviceTest#silentPresetStreamsReportLiveRoutesOnlyWhilePlaying,$p.HiFiDeviceTest#retiringTrackCannotClearReplacementRoute,$p.HiFiSettingsUiTest" "$p.test/androidx.test.runner.AndroidJUnitRunner"
adb logcat -d -s HiFiCheck:I | grep Preset | tail -3
```

再手动低音量播放本地 PCM 文件，确认仍按源文件格式播放。在系统输出选择器切换耳机和扬声器，检查实际路由文字随之更新。断开耳机后确认已连接列表刷新，停止播放后不再显示正在输出。切换到 USB 独占时隐藏无线区域，不自动切回系统输出。

## TP55 独占连接短测

手机 API 37，TP55（USB 3302:4383，UAC2）。实测在取得音频控制接口前读取时钟范围和当前采样率均失败，取得控制接口后可识别 8 档采样率和 3 档整数位深。添加 768 kHz 之前，应用连接与重新连接均报告 24 种 PCM 组合。

仅在连接 TP55 并已通过应用授予 USB 权限时运行以下测试。测试会临时独占 DAC，切换采样率并发送全零 PCM。建议先摘下耳机，避免切换时设备产生瞬态声。

```bash
adb shell am instrument -w -e usbDacTest true -e class com.hujiayucc.fretlogic.UsbDacDeviceTest com.hujiayucc.fretlogic.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s DacCheck:I
```

实测 44.1 kHz / 16 位、48 kHz / 16 位、192 kHz / 24 位、384 kHz / 32 位和 48 kHz / 24 位均完成静音传输。192 和 384 kHz 每档连续发送 600 毫秒，完成帧数与写入帧数相等，未报告欠载。此测试不覆盖实际听感、逐位数字采集、DSD 或 DoP。

新版短测还会检查 768 kHz 的 16、24、32 位整数 PCM。仅当 DAC 报告相应时钟范围且端点带宽足够时才会开放该档。768 kHz 已通过模拟 USB 分包和带宽检查，TP55 的 768 kHz 实机传输待验证。

## 外接 DAC 进一步验收清单

1. 先调低硬件音量，断开耳机或关闭功放，用 DAC 面板和数字采集设备确认模式。系统音量可能完全无效。
2. 插入 UAC1 或 UAC2 DAC，确认没有自动接管或播放。选择设备并拒绝授权，检查停止提示。重新连接并授权后核对设备、可选格式及独占状态。
3. 分别播放已知 PCM WAV 和 FLAC 测试向量。核对 16、24、24 有效位装入 32 位容器、32 位，检查采样时钟和捕获样本。对支持的设备覆盖 44.1、48、88.2、96、176.4、192、352.8、384、768 kHz。未知时钟、隐式反馈或无匹配格式时拒绝启动。
4. DSD 仅处理立体声 DSF 和未压缩 DFF。Native 按设备声明与已知配置匹配 DSD64 至 DSD512。DoP 分别以 176.4 和 352.8 kHz 封装 DSD64 和 DSD128。核对 DAC 指示和采集位序后再接入耳机。DSD 不经过软件音量、混音、重采样或淡入淡出。
5. 对未匹配设备、未知固件、压缩 DFF、断开连接、焦点丢失和传输中断做反向测试。USB 模式下不得从扬声器继续播放。重新连接后核对硬件音量控制以及时钟反馈的稳定性。
6. 设备能打开、面板显示采样率或脚本通过，都不足以证明实际 USB 链路逐位一致。需记录 DAC 型号、固件、USB 接口、采样率、位深、采集结果和欠载次数。

Native 初始配置参考 [Linux USB 音频设备兼容表](https://github.com/torvalds/linux/blob/master/sound/usb/quirks.c)，限定 Pro-Ject 2772:0230 和 Amanero 16d0:0a23、16d0:071a 的已知版本。仅尝试匹配的接口，尚未完成这些设备的硬件验收。
