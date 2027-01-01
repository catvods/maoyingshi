import 'package:material_ui/material_ui.dart';

/// 主题状态统一的 Dart 侧信号：结构（home_theme_id）、配色
/// （theme_profile_v2_json）与合并标记（merged_theme_id）三份
/// 存储由宿主对账（C1ScreenActivity.reconcileThemeState），
/// 任一入口单独切换结构或配色后 bump 这里，merged_theme.dart
/// 监听后重读合并标记，库卡片「当前」与细调/底栏声明不陈旧。
/// 单独成文件避免 home/global 与 merged 循环导入。
final ValueNotifier<int> themeStateRevision = ValueNotifier<int>(0);

void bumpThemeStateRevision() {
  themeStateRevision.value++;
}
