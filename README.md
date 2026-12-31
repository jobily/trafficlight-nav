# 红绿灯领航车机版

车机红绿灯倒计时与超视距探测 APP。参考"红绿灯领航"（星路智联）的功能形态，用**百度地图灯态服务**作为灯态数据源重新实现。

> ⚠️ 安全提示：本应用仅作驾驶辅助参考，倒计时数据来自信号灯配时挖掘模型，可能存在偏差。请始终以实际路面情况为准，遵守交通规则。

## 功能

| 功能 | 状态 | 说明 |
|---|---|---|
| 主界面倒计时 | ✅ | 超大读秒 + 灯色圆点 + 手动/自动模拟循环 |
| 轨迹探灯（实车） | ✅ | GPS 定位 → 百度 `probe_lamp` → 前方 2km 内第一个有灯路口的实时灯态 |
| 固定路口轮询 | ✅ | 按自定义 linkid 调百度 `dynamic_lamp_search`（调试用） |
| 悬浮窗 | ✅ | 前台服务 + `SYSTEM_ALERT_WINDOW` 常驻悬浮窗，可拖动，全屏应用之上显示 |
| 语音播报 | ✅ | 系统 TTS：灯色变化播报 + 红灯末段"绿灯即将放行"提醒（即时/舒缓/静音三档） |
| 开机/上电自启 | ✅ | BOOT_COMPLETED + 比亚迪 DiLink（ACC_ON/POWER_ON/IGNITION_ON/WAKEUP 等）+ 通用车机 ACC 广播 |
| 超视距列表页 | ⚠️ | 前方 2km 红绿灯列表，目前为模拟数据 |

## 数据链路

```
GPS 定位 (LocationProvider, 5s/10m)
        │  经纬度 + 航向 + 速度 (wgs84)
        ▼
百度灯态服务 probe_lamp (POST, ≤3s 节流)
        │  前方路口: distance / lamps[linkid, lamp_status, count_down]
        ▼
SharedLightState (全局灯态总线)
        ├─→ MainActivity（主界面读秒, CountdownManager）
        ├─→ FloatingWindowService（悬浮窗 + 语音播报）
        └─→ TrafficLightsActivity（超视距列表, 待接入）
```

`dynamic_lamp_search`（按 linkid）作为补充/调试数据源，与探灯结果互为回退；无真实数据时回退到模拟模式。

## 构建

1. Android Studio 打开项目（AGP 8.x / Kotlin 1.9 / minSdk 21 / targetSdk 34）。
2. 配置百度地图 AK（**服务端类型 AK**，灯态接口仅支持服务端 AK）：
   - 方式一：`gradle.properties` 中加入 `baidu.ak=你的AK`
   - 方式二：命令行 `-Pbaidu.ak=xxx`（CI 通过 GitHub Secret 注入）
   - 未配置时应用可运行，进入模拟模式。
3. 构建运行：`./gradlew assembleDebug`。

## 百度灯态服务申请

- 控制台创建应用获取 AK：https://lbsyun.baidu.com
- 灯态接口文档：
  - 前向路口灯态查询（probe_lamp）：https://lbsyun.baidu.com/docs/webapi/lamp_service/countlight/probe
  - 红绿灯动态查询（dynamic_lamp_search）：https://lbs.baidu.com/docs/webapi/lamp_service/countlight/route
- 注意：灯态服务属于车联网动态数据能力，**需要企业认证并通过工单/商务申请开通**，个人 AK 直接调用会返回无权限。灯态数据覆盖范围以百度官方为准。

## 权限说明

- 定位（前台+后台）：轨迹探灯必需
- 悬浮窗：需在系统设置授予"显示在其他应用上层"
- 前台服务（specialUse）：保持悬浮窗常驻
- 开机自启：车机上电自动拉起悬浮窗（可在设置中关闭）

## 已知限制

1. **AK 权限**：灯态服务未开通前，探灯接口返回错误，应用自动回退模拟模式。
2. **后台启动限制**：Android 12+ 对后台拉起前台服务有严格限制；BOOT_COMPLETED 场景可用，部分车厂 ACC 广播可能被系统拦截，需在各车机上实测（比亚迪 DiLink 一般放行自有广播）。
3. **倒计时精度**：百度挖掘数据置信度有限（响应含 confidence 字段），倒计时 10000 表示无数据，代码已处理为 0。
4. **linkid 来源**：`dynamic_lamp_search` 需要知道路口 linkid，实车场景请使用探灯模式。

## 版本

- v2.6.0（基线）：主界面 / 设置 / 超视距页 / linkid 轮询
- v2.7.0（本次改造）：+ 轨迹探灯数据链路、悬浮窗前台服务、系统 TTS 语音播报、开机/比亚迪上电自启动、探灯与自启动设置开关、CountdownManager 多监听器改造
