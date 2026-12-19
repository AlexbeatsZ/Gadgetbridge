# Pixel branding and Settings appearance

2026-11-15: user supplied pixel-icons-2026.zip and requested names 手环 / 洗衣机 / 快递, plus Google Settings inspired appearance.

## Reference implementations
- AOSP SettingsLib/Spa: https://github.com/aosp-mirror/platform_frameworks_base/tree/main/packages/SettingsLib/Spa
- Android Now in Android settings: https://github.com/android/nowinandroid/tree/main/feature/settings

Use existing Material/AndroidX components, large page titles, semantic surface colors, 16–24dp spacing and grouped preference rows. Follow system light/dark mode; preserve dynamic colors where already supported. Do not add a web runtime or migrate application architecture for appearance alone.

## Application scope
- Mainline app name 手环. Preserve upstream and license attribution.
- Replace launcher adaptive, round, density and monochrome layers.
- Settings use an accessible large heading and tonal, ripple-enabled preference rows; preserve native widgets, navigation and search.
- Plain, screen, dialog, text, dropdown, checkbox and compat-switch preferences share the same row layout through the existing AndroidX preference theme overlay. Each specialized preference retains its native widget and dialog style. Seekbar and other custom layouts retain their required controls.
- Use start/end and top/bottom padding and margins so the supported API 23 layout keeps its spacing.

## Runtime icon reuse and cleanup
- Mainline `splash_icon` aliases the new launcher foreground on API 24+, so the splash screen and welcome page use the approved band artwork from one vector source. API 23 reuses the density-specific launcher bitmap because its platform vector parser fails to load the gradient foreground. Both paths are covered by resource-loading regression tests. Flavor-specific upstream art and license attribution remain available to their existing variants.
- The drawer header and sleep-alarm widget preview resolve the flavor's `mipmap/ic_launcher`. The nine duplicate `drawable-*/ic_launcher.png` files in main/nightly have no remaining references and were removed.
- The main round launcher icon aliases `mipmap/ic_launcher`, avoiding five identical bitmap copies and a duplicate adaptive XML while resolving density/API variants normally. Other flavors keep their own qualified launcher resources.
- Release APKs use the existing Mainline Debug signing configuration, matching the previous personal releases. Keep one current APK in the mainline debug output directory.

## Shared color roles (2026-11-15 correction)
- The first preview mixed Gadgetbridge static neutral surfaces with Material dynamic colors in the other apps. Default/new Gadgetbridge theme now uses dynamic colors, including onboarding and every fallback read. Existing explicit theme choices are retained.
- Shared color roles: page background=surface; preference/machine groups=surfaceContainerLow; main text=onSurface; summary/icons=onSurfaceVariant; section/action accents=primary. Light/dark follow the system when using dynamic colors.
- Material Components Color Theming reference: https://github.com/material-components/material-components-android/blob/master/docs/theming/Color.md

## Existing-install upgrade migration (2026.11.5)
- K70 retained `pref_key_theme=system` after upgrading to 2026.11.4. Changing the XML default and fallback values only affected missing preferences, so the installed app kept its static system palette.
- Preference migration 73 runs through `GBPrefsMigrator` during `GBApplication.onCreate`, before night-mode initialization and activity theme selection. It changes saved `system` to `dynamic` once. The existing migration editor persists the theme and migration version together.
- Explicit `light`, `dark`, `dynamic`, accent, AMOLED and other saved preferences retain their values. Once migration 73 completes, a later manual `system` selection survives subsequent starts.
- Regression coverage includes the registered migration chain, unrelated saved preferences, explicit theme choices, repeated startup after a manual change, and the production application startup path followed by light/dark theme selection.
- Existing XML and programmatic settings explicitly reference `preference_checkbox`, overriding theme-provided layouts. Its old renderer has been replaced by a layout alias to `preference_settings`, retaining the resource ID and widget contract across existing callers. The real Settings Activity regression checks these rows resolve to the shared layout with 20dp corners and `colorSurfaceContainerLow`.

## S4 保持清醒（2026-11-26）

- 规则列表及规则编辑必须继承共用设置Activity/Fragment，复用`activity_settings`的大标题/边距、`preference_settings`圆角行与主题Material开关；不能只使用相同颜色却另写一套表单。
- 名称、重复星期、提醒方式、确认/重复时长沿用共用Material偏好对话框；起止时间用MaterialTimePicker。编辑草稿和保存/返回语义保留。
- 监测说明收进说明对话框，主页面以状态、规则、提醒测试三部分呈现。真实截图由安装后的K70截取，不再用手工网页示意代表Pixel主题。

- 共用设置刷新只处理持久化选项；`isPersistent=false`草稿值由编辑器管理，不能重读SharedPreferences覆盖。多选项尤其不能把自身可变Set直接传回`setValues`（内部先clear，会丢失选择）。

## 设备页与仪表板（2026-12-19）

- 设备页和关于页不叠加背景图。仅空设备列表显示配对提示。仪表板与设备卡片使用 colorSurfaceContainerLow，沿用动态配色和已有卡片开关，编辑状态保留虚线。
- 设备卡片两侧各 16dp，文件夹子设备另缩进 16dp。操作按原顺序在 Flexbox 中排列，常规每行五列，最窄 60dp 自动换行。使用 24dp 图标和短标签，保留原有长按、完整描述、实时电量、心率、更多菜单和自定义排序。
- 步数、距离和睡眠按原开关和有效数据决定是否展示，使用带数值的目标进度行，达标显示勾选标记。点击打开各自图表。心率测量使用原生环形进度。关于页保留原项目署名及许可信息。
