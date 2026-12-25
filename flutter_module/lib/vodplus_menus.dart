import 'package:flutter/services.dart' show MethodChannel;

/// VodPlus 长按菜单：原生侧查模块 menus 并弹窗。
/// 返回 true 表示已弹出模块菜单；false/异常时调用方保留原长按行为。
const MethodChannel _channel = MethodChannel('vodplus/menus');

Future<bool> showVodPlusMenus(
  String position,
  Map<String, Object?> selection,
) async {
  try {
    final bool? shown = await _channel.invokeMethod<bool>('showMenus', {
      'position': position,
      'selection': selection,
    });
    return shown ?? false;
  } catch (_) {
    return false;
  }
}
