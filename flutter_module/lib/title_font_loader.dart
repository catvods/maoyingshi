import 'dart:io' show File;
import 'dart:typed_data' show ByteData, Uint8List;
import 'package:flutter/services.dart' show FontLoader, MethodChannel;

/// 标题字体（衬线/文楷）的按需加载：两款字体不再随包内置，改走「标题字体」模块。
///
/// 流程：主题（或编辑器预览）要用 NotoSerifSC / LXGWWenKaiLite 时，
/// 先问宿主拿模块目录里的字体文件路径，读出字节后经 [FontLoader] 注册到当前引擎；
/// 未安装/已关闭/已损坏/已过期、路径为空或注册失败时返回 false，
/// 调用方经 [effectiveTitleFontFamily] 回落系统默认字体。
///
/// 已注册字体无法从引擎注销：运行中关/删字体模块后，靠每次
/// [ensureTitleFontLoaded] 都重新问宿主（不再凭已注册缓存短路）更新
/// 可用性，渲染侧用 [effectiveTitleFontFamily] 不再引用该 family，
/// 下次进页面/切主题即回落系统字体；当前已绘画面不强制重绘。
const MethodChannel _fontChannel =
    MethodChannel('com.github.maoyingshi.osc.tv/ui_config');

/// 已注册进当前引擎的字体 family（进程内常驻，随缓存引擎共存亡）。
final Set<String> _loadedFamilies = <String>{};

/// 最近一次向宿主确认不可用的 family（模块关/删/损坏/过期或文件缺失）。
final Set<String> _unavailableFamilies = <String>{};

/// 本包管理的字体 family（与 ModuleDefinition.FONTS.files 一致）。
bool isModuleTitleFontFamily(String? family) =>
    family == 'NotoSerifSC' || family == 'LXGWWenKaiLite';

/// 渲染时实际可用的 family：已知不可用（模块关/删等）返回 null 回落
/// 系统字体，即使该字体此前已注册进引擎无法注销。尚未确认过的 family
/// 原样返回（首次渲染前调用方会先 ensure）。
String? effectiveTitleFontFamily(String? family) {
  if (family == null) return null;
  return _unavailableFamilies.contains(family) ? null : family;
}

/// 确保 [family] 已注册进当前引擎且当前仍可用。每次都向宿主复查：
/// 模块关/删/损坏/过期后宿主返回空路径，记为不可用并返回 false；
/// 已注册且仍可用直接返回 true 不重复读文件。未注册则读字节注册。
Future<bool> ensureTitleFontLoaded(String family) async {
  try {
    final String? path =
        await _fontChannel.invokeMethod<String>('getFontFilePath', family);
    if (path == null || path.isEmpty) {
      _unavailableFamilies.add(family);
      return false;
    }
    _unavailableFamilies.remove(family);
    if (_loadedFamilies.contains(family)) return true;
    final Uint8List bytes = await File(path).readAsBytes();
    if (bytes.isEmpty) {
      _unavailableFamilies.add(family);
      return false;
    }
    final FontLoader loader = FontLoader(family);
    loader.addFont(Future<ByteData>.value(ByteData.sublistView(bytes)));
    await loader.load();
    _loadedFamilies.add(family);
    return true;
  } catch (_) {
    _unavailableFamilies.add(family);
    return false;
  }
}

/// 手动选了模块字体而模块不可用时，弹宿主四态可点击提示直达模块页
/// 标题字体行（去下载/去开启/去重新下载）。自动路径不要调用。
Future<void> showFontsModulePrompt() async {
  try {
    await _fontChannel.invokeMethod<void>('showModulePrompt', 'fonts');
  } catch (_) {
    // 宿主不支持时静默：预览已回落系统字体。
  }
}
