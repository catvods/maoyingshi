import 'dart:convert' show jsonDecode, jsonEncode;

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import 'home_theme.dart';

/// 条件生效规则 (ported in spirit from Koreplay's theme rules,
/// reimplemented here): pick the home theme by context — config /
/// site / category text, orientation, device class, light/dark,
/// weekday and time of day. The persisted manual selection
/// (homeThemeId) is never rewritten; a matching rule only decides
/// what the home renders right now, so removing every rule returns
/// exactly the manual theme.
/// A half-set window (only start or only end) used to be stored
/// as-is and then silently ignored by evaluate/summary — the
/// user set 22:00 and the rule fired all day. Normalise on load:
/// half-set = no window; equal start/end (empty [h, h) window,
/// never fires) widens to that one hour.
int _normStart(int start, int end) {
  final int s = start.clamp(-1, 23).toInt();
  final int e = end.clamp(-1, 24).toInt();
  return (s < 0 || e < 0) ? -1 : s;
}

int _normEnd(int start, int end) {
  final int s = start.clamp(-1, 23).toInt();
  final int e = end.clamp(-1, 24).toInt();
  if (s < 0 || e < 0) return -1;
  return e == s ? s + 1 : e;
}

class ThemeConditionRule {
  const ThemeConditionRule({
    required this.id,
    this.enabled = true,
    this.priority = 0,
    this.themeId = '',
    this.configContains = '',
    this.siteContains = '',
    this.categoryContains = '',
    this.orientation = 'any',
    this.device = 'any',
    this.brightness = 'any',
    this.weekdays = const <int>[],
    this.startHour = -1,
    this.endHour = -1,
  });

  final String id;
  final bool enabled;

  /// Higher wins; ties keep list order.
  final int priority;

  /// Home theme id to render ('' = built-in default home).
  final String themeId;

  /// Case-insensitive substring matches; '' = any.
  final String configContains;
  final String siteContains;
  final String categoryContains;

  /// any | portrait | landscape
  final String orientation;

  /// any | phone | tablet | large
  final String device;

  /// any | light | dark
  final String brightness;

  /// DateTime.weekday values (1=Mon..7=Sun); empty = any day.
  final List<int> weekdays;

  /// Hour window [startHour, endHour); -1 = any time. A window
  /// with start > end wraps past midnight (22→6 = night).
  final int startHour;
  final int endHour;

  ThemeConditionRule copyWith({
    bool? enabled,
    int? priority,
    String? themeId,
    String? configContains,
    String? siteContains,
    String? categoryContains,
    String? orientation,
    String? device,
    String? brightness,
    List<int>? weekdays,
    int? startHour,
    int? endHour,
  }) {
    return ThemeConditionRule(
      id: id,
      enabled: enabled ?? this.enabled,
      priority: priority ?? this.priority,
      themeId: themeId ?? this.themeId,
      configContains: configContains ?? this.configContains,
      siteContains: siteContains ?? this.siteContains,
      categoryContains: categoryContains ?? this.categoryContains,
      orientation: orientation ?? this.orientation,
      device: device ?? this.device,
      brightness: brightness ?? this.brightness,
      weekdays: weekdays ?? this.weekdays,
      startHour: startHour ?? this.startHour,
      endHour: endHour ?? this.endHour,
    );
  }

  Map<String, Object?> toJson() => <String, Object?>{
        'id': id,
        'enabled': enabled,
        'priority': priority,
        'themeId': themeId,
        'config': configContains,
        'site': siteContains,
        'category': categoryContains,
        'orientation': orientation,
        'device': device,
        'brightness': brightness,
        'weekdays': weekdays,
        'startHour': startHour,
        'endHour': endHour,
      };

  static ThemeConditionRule? fromJson(Object? raw) {
    if (raw is! Map) return null;
    String s(String k) => '${raw[k] ?? ''}';
    int n(String k, int d) =>
        raw[k] is num ? (raw[k] as num).toInt() : d;
    final List<int> days = <int>[];
    final Object? wd = raw['weekdays'];
    if (wd is List) {
      for (final Object? v in wd) {
        if (v is num && v >= 1 && v <= 7 && !days.contains(v.toInt())) {
          days.add(v.toInt());
        }
      }
      days.sort();
    }
    String pick(String v, List<String> allowed) =>
        allowed.contains(v) ? v : 'any';
    return ThemeConditionRule(
      id: s('id').isEmpty ? 'rule-${raw.hashCode}' : s('id'),
      enabled: raw['enabled'] != false,
      priority: n('priority', 0),
      themeId: s('themeId'),
      configContains: s('config'),
      siteContains: s('site'),
      categoryContains: s('category'),
      orientation:
          pick(s('orientation'), const <String>['any', 'portrait', 'landscape']),
      device: pick(
          s('device'), const <String>['any', 'phone', 'tablet', 'large']),
      brightness:
          pick(s('brightness'), const <String>['any', 'light', 'dark']),
      weekdays: days,
      startHour: _normStart(n('startHour', -1), n('endHour', -1)),
      endHour: _normEnd(n('startHour', -1), n('endHour', -1)),
    );
  }

  String get summary {
    final List<String> parts = <String>[];
    if (configContains.isNotEmpty) parts.add('接口含「$configContains」');
    if (siteContains.isNotEmpty) parts.add('站源含「$siteContains」');
    if (categoryContains.isNotEmpty) parts.add('分类含「$categoryContains」');
    if (orientation == 'portrait') parts.add('竖屏');
    if (orientation == 'landscape') parts.add('横屏');
    if (device == 'phone') parts.add('手机');
    if (device == 'tablet') parts.add('平板');
    if (device == 'large') parts.add('大屏/TV');
    if (brightness == 'light') parts.add('浅色');
    if (brightness == 'dark') parts.add('深色');
    if (weekdays.isNotEmpty) {
      const List<String> names = <String>['一', '二', '三', '四', '五', '六', '日'];
      parts.add('周${weekdays.map((int d) => names[d - 1]).join('/')}');
    }
    if (startHour >= 0 && endHour > startHour) {
      parts.add('$startHour:00–$endHour:00');
    } else if (startHour >= 0 && endHour >= 0 && endHour < startHour) {
      parts.add('$startHour:00–次日$endHour:00');
    }
    return parts.isEmpty ? '无条件（总是生效）' : parts.join(' · ');
  }
}

/// The context a rule is evaluated against, captured by the home.
class ThemeRuleContext {
  const ThemeRuleContext({
    this.config = '',
    this.site = '',
    this.category = '',
    this.landscape = false,
    this.width = 0,
    this.dark = false,
    this.now,
  });

  final String config;
  final String site;
  final String category;
  final bool landscape;
  final double width;
  final bool dark;
  final DateTime? now;

  String get deviceClass =>
      width >= 1024 ? 'large' : (width >= 600 ? 'tablet' : 'phone');
}

/// Why a rule did or did not fire — the 为什么没生效 diagnosis.
class ThemeRuleVerdict {
  const ThemeRuleVerdict(this.rule, this.reasons);
  final ThemeConditionRule rule;

  /// Empty = matched. Otherwise one line per failed condition.
  final List<String> reasons;
  bool get matched => reasons.isEmpty;
}

ThemeRuleVerdict evaluateThemeRule(
    ThemeConditionRule rule, ThemeRuleContext ctx) {
  final List<String> reasons = <String>[];
  if (!rule.enabled) reasons.add('规则已关闭');
  bool contains(String needle, String hay, String label) {
    if (needle.isEmpty) return true;
    if (hay.toLowerCase().contains(needle.toLowerCase())) return true;
    reasons.add('$label「$hay」不含「$needle」');
    return false;
  }

  contains(rule.configContains, ctx.config, '接口');
  contains(rule.siteContains, ctx.site, '站源');
  contains(rule.categoryContains, ctx.category, '分类');
  if (rule.orientation == 'portrait' && ctx.landscape) {
    reasons.add('当前横屏，规则要竖屏');
  }
  if (rule.orientation == 'landscape' && !ctx.landscape) {
    reasons.add('当前竖屏，规则要横屏');
  }
  if (rule.device != 'any' && rule.device != ctx.deviceClass) {
    reasons.add('当前设备类 ${ctx.deviceClass}，规则要 ${rule.device}');
  }
  if (rule.brightness == 'dark' && !ctx.dark) reasons.add('当前浅色，规则要深色');
  if (rule.brightness == 'light' && ctx.dark) reasons.add('当前深色，规则要浅色');
  final DateTime now = ctx.now ?? DateTime.now();
  if (rule.weekdays.isNotEmpty && !rule.weekdays.contains(now.weekday)) {
    reasons.add('今天周${now.weekday}不在规则星期内');
  }
  if (rule.startHour >= 0 && rule.endHour == rule.startHour) {
    reasons.add('时段起止相同（${rule.startHour}:00–${rule.endHour}:00），永不命中，请改结束时间');
  } else if (rule.startHour >= 0 && rule.endHour >= 0) {
    final int h = now.hour;
    final bool inside = rule.startHour <= rule.endHour
        ? (h >= rule.startHour && h < rule.endHour)
        : (h >= rule.startHour || h < rule.endHour);
    if (!inside) reasons.add('当前 $h 点不在 ${rule.startHour}–${rule.endHour} 点内');
  }
  return ThemeRuleVerdict(rule, reasons);
}

/// The winning rule for [ctx], or null when none matches (the
/// manual homeThemeId then renders, unchanged).
ThemeConditionRule? winningThemeRule(
    List<ThemeConditionRule> rules, ThemeRuleContext ctx) {
  ThemeConditionRule? best;
  for (final ThemeConditionRule rule in rules) {
    if (!evaluateThemeRule(rule, ctx).matched) continue;
    if (best == null || rule.priority > best.priority) best = rule;
  }
  return best;
}

/// Effective home theme id for [ctx]: winning rule's theme, else
/// the manual selection.
String effectiveHomeThemeId(ThemeRuleContext ctx) {
  final ThemeConditionRule? winner = winningThemeRule(themeRules.value, ctx);
  return winner?.themeId ?? homeThemeId.value;
}

final ValueNotifier<List<ThemeConditionRule>> themeRules =
    ValueNotifier<List<ThemeConditionRule>>(const <ThemeConditionRule>[]);

const MethodChannel _rulesChannel =
    MethodChannel('com.github.maoyingshi.osc.tv/ui_config');

bool _rulesLoaded = false;

/// Loads persisted rules from the host. Never throws; a malformed
/// stored value degrades to no rules (manual theme renders).
Future<void> loadThemeRules({bool force = false}) async {
  if (_rulesLoaded && !force) return;
  try {
    final String? raw =
        await _rulesChannel.invokeMethod<String>('getThemeConditionRules');
    // Only latch on a successful read: a first call before the host
    // channel is ready used to mark loaded forever, so stored rules
    // never arrived until the library page force-reloaded them.
    _rulesLoaded = true;
    if (raw == null || raw.isEmpty) {
      themeRules.value = const <ThemeConditionRule>[];
      return;
    }
    final Object? decoded = jsonDecode(raw);
    if (decoded is! List) {
      themeRules.value = const <ThemeConditionRule>[];
      return;
    }
    final List<ThemeConditionRule> rules = <ThemeConditionRule>[];
    for (final Object? item in decoded) {
      final ThemeConditionRule? rule = ThemeConditionRule.fromJson(item);
      if (rule != null) rules.add(rule);
    }
    themeRules.value = rules;
  } catch (_) {
    // Keep whatever is in memory; home must never break on rules.
  }
}

/// Applies in memory at once; returns whether the host persisted
/// it, so the editor can warn instead of silently losing the rule
/// on next launch when the channel write fails.
Future<bool> saveThemeRules(List<ThemeConditionRule> rules) async {
  themeRules.value = List<ThemeConditionRule>.unmodifiable(rules);
  try {
    await _rulesChannel.invokeMethod<void>(
      'setThemeConditionRules',
      jsonEncode(rules.map((ThemeConditionRule r) => r.toJson()).toList()),
    );
    _rulesLoaded = true;
    return true;
  } catch (_) {
    return false;
  }
}
