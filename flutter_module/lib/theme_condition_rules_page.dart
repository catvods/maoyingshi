import 'dart:async' show unawaited;

import 'package:material_ui/material_ui.dart';

import 'home_theme.dart';
import 'theme_condition_rules.dart';
import 'ui_glass.dart';
import 'ui_style.dart';

/// 条件生效规则 editor: visual rule list + per-rule form + a
/// 为什么没生效 diagnosis against the last home context the home
/// page captured (site/category/orientation at open time).
class ThemeConditionRulesPage extends StatefulWidget {
  const ThemeConditionRulesPage({super.key, this.contextHint});

  /// Home context snapshot for diagnosis; null = diagnose against
  /// this page's own orientation/brightness only.
  final ThemeRuleContext? contextHint;

  @override
  State<ThemeConditionRulesPage> createState() =>
      _ThemeConditionRulesPageState();
}

class _ThemeConditionRulesPageState extends State<ThemeConditionRulesPage> {
  @override
  void initState() {
    super.initState();
    unawaited(loadThemeRules(force: true));
    unawaited(loadUserThemes());
  }

  ThemeRuleContext _ctx(BuildContext context) {
    final ThemeRuleContext? hint = widget.contextHint;
    final Size size = MediaQuery.sizeOf(context);
    return ThemeRuleContext(
      config: hint?.config ?? '',
      site: hint?.site ?? '',
      category: hint?.category ?? '',
      landscape: size.width > size.height,
      width: size.width,
      dark: Theme.of(context).brightness == Brightness.dark,
    );
  }

  Future<void> _edit(ThemeConditionRule? existing) async {
    final ThemeConditionRule? saved =
        await Navigator.of(context).push<ThemeConditionRule>(
      MaterialPageRoute<ThemeConditionRule>(
        builder: (_) => _RuleEditPage(existing: existing),
      ),
    );
    if (saved == null) return;
    final List<ThemeConditionRule> rules =
        List<ThemeConditionRule>.of(themeRules.value);
    final int at = rules.indexWhere((ThemeConditionRule r) => r.id == saved.id);
    if (at >= 0) {
      rules[at] = saved;
    } else {
      rules.add(saved);
    }
    final bool persisted = await saveThemeRules(rules);
    if (!mounted) return;
    if (!persisted) _warnNotPersisted();
    setState(() {});
  }

  void _warnNotPersisted() {
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(content: Text('规则已在本页生效，但保存失败，重启后可能丢失')),
    );
  }

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final ThemeRuleContext ctx = _ctx(context);
    return Scaffold(
      appBar: AppBar(title: const Text('条件生效规则')),
      floatingActionButton: FloatingActionButton.extended(
        onPressed: () => _edit(null),
        icon: const Icon(Icons.add),
        label: const Text('新建规则'),
      ),
      body: ValueListenableBuilder<List<ThemeConditionRule>>(
        valueListenable: themeRules,
        builder: (BuildContext context, List<ThemeConditionRule> rules,
            Widget? _) {
          final ThemeConditionRule? winner = winningThemeRule(rules, ctx);
          return ListView(
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 96),
            children: <Widget>[
              Text(
                '按接口/站源/分类/横竖屏/设备/深浅色/星期/时段选首页主题，'
                '优先级高的胜出；没有规则命中时用手动选的主题，规则不会改掉手动选择。',
                style: TextStyle(fontSize: 13, color: scheme.onSurfaceVariant),
              ),
              const SizedBox(height: 8),
              Text(
                winner == null
                    ? '当前上下文无规则命中 → 手动主题「${homeThemeEntry(homeThemeId.value).name}」'
                    : '当前命中 → 「${homeThemeEntry(winner.themeId).name}」'
                        '（优先级 ${winner.priority}）',
                style: TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w600,
                    color: scheme.onSurface),
              ),
              const SizedBox(height: 12),
              if (rules.isEmpty)
                const Padding(
                  padding: EdgeInsets.symmetric(vertical: 32),
                  child: Center(child: Text('还没有规则，点右下新建')),
                ),
              for (final ThemeConditionRule rule in rules)
                _ruleCard(context, rule, ctx, winner),
            ],
          );
        },
      ),
    );
  }

  Widget _ruleCard(BuildContext context, ThemeConditionRule rule,
      ThemeRuleContext ctx, ThemeConditionRule? winner) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final ThemeRuleVerdict verdict = evaluateThemeRule(rule, ctx);
    final bool isWinner = winner?.id == rule.id;
    return Card(
      color: glassButtonColor(context, scheme.surfaceContainerLow),
      elevation: uiConfig.value.globalGlassActive ? 3 : 0,
      shadowColor: Colors.black.withAlpha(64),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: BorderSide(
            color: isWinner ? scheme.primary : scheme.outlineVariant),
      ),
      child: Padding(
        padding: const EdgeInsets.fromLTRB(14, 10, 8, 12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Row(
              children: <Widget>[
                Expanded(
                  child: Text(
                    '「${homeThemeEntry(rule.themeId).name}」 · 优先级 ${rule.priority}'
                    '${isWinner ? ' · 当前生效' : ''}',
                    style: const TextStyle(
                        fontSize: 15, fontWeight: FontWeight.w600),
                  ),
                ),
                UiStyleSwitch(
                  value: rule.enabled,
                  onChanged: (bool v) async {
                    final List<ThemeConditionRule> rules =
                        List<ThemeConditionRule>.of(themeRules.value);
                    final int at = rules
                        .indexWhere((ThemeConditionRule r) => r.id == rule.id);
                    if (at >= 0) rules[at] = rule.copyWith(enabled: v);
                    final bool persisted = await saveThemeRules(rules);
                    if (!mounted) return;
                    if (!persisted) _warnNotPersisted();
                    setState(() {});
                  },
                ),
              ],
            ),
            Text(rule.summary,
                style:
                    TextStyle(fontSize: 13, color: scheme.onSurfaceVariant)),
            const SizedBox(height: 4),
            Text(
              verdict.matched
                  ? (isWinner ? '诊断：条件全中，正在生效' : '诊断：条件全中，但优先级输给胜出规则')
                  : '为什么没生效：${verdict.reasons.join('；')}',
              style: TextStyle(
                  fontSize: 12.5,
                  color: verdict.matched
                      ? scheme.primary
                      : scheme.onSurfaceVariant),
            ),
            Row(
              mainAxisAlignment: MainAxisAlignment.end,
              children: <Widget>[
                TextButton(
                    onPressed: () => _edit(rule), child: const Text('编辑')),
                TextButton(
                  onPressed: () async {
                    final bool persisted = await saveThemeRules(themeRules.value
                        .where((ThemeConditionRule r) => r.id != rule.id)
                        .toList());
                    if (!mounted) return;
                    if (!persisted) _warnNotPersisted();
                    setState(() {});
                  },
                  child: const Text('删除'),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

class _RuleEditPage extends StatefulWidget {
  const _RuleEditPage({this.existing});
  final ThemeConditionRule? existing;

  @override
  State<_RuleEditPage> createState() => _RuleEditPageState();
}

class _RuleEditPageState extends State<_RuleEditPage> {
  late String _themeId;
  late int _priority;
  late String _orientation;
  late String _device;
  late String _brightness;
  late Set<int> _weekdays;
  late int _startHour;
  late int _endHour;
  final TextEditingController _config = TextEditingController();
  final TextEditingController _site = TextEditingController();
  final TextEditingController _category = TextEditingController();

  @override
  void initState() {
    super.initState();
    final ThemeConditionRule? r = widget.existing;
    _themeId = r?.themeId ?? homeThemeId.value;
    _priority = r?.priority ?? 0;
    _orientation = r?.orientation ?? 'any';
    _device = r?.device ?? 'any';
    _brightness = r?.brightness ?? 'any';
    _weekdays = Set<int>.of(r?.weekdays ?? const <int>[]);
    _startHour = r?.startHour ?? -1;
    _endHour = r?.endHour ?? -1;
    _config.text = r?.configContains ?? '';
    _site.text = r?.siteContains ?? '';
    _category.text = r?.categoryContains ?? '';
  }

  @override
  void dispose() {
    _config.dispose();
    _site.dispose();
    _category.dispose();
    super.dispose();
  }

  Widget _chips(String label, List<(String, String)> options, String value,
      ValueChanged<String> onPick) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 6),
      child: Row(
        children: <Widget>[
          SizedBox(width: 64, child: Text(label)),
          Expanded(
            child: Wrap(
              spacing: 8,
              children: <Widget>[
                for (final (String v, String text) in options)
                  ChoiceChip(
                    label: Text(text),
                    selected: value == v,
                    onSelected: (_) => setState(() => onPick(v)),
                  ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final List<HomeThemeEntry> themes = <HomeThemeEntry>[
      ...homeThemeCatalog,
      ...userThemes.value,
    ];
    return Scaffold(
      appBar: AppBar(
        title: Text(widget.existing == null ? '新建规则' : '编辑规则'),
        actions: <Widget>[
          TextButton(
            onPressed: () {
              Navigator.of(context).pop(ThemeConditionRule(
                id: widget.existing?.id ??
                    'rule-${DateTime.now().microsecondsSinceEpoch}',
                enabled: widget.existing?.enabled ?? true,
                priority: _priority,
                themeId: _themeId,
                configContains: _config.text.trim(),
                siteContains: _site.text.trim(),
                categoryContains: _category.text.trim(),
                orientation: _orientation,
                device: _device,
                brightness: _brightness,
                weekdays: _weekdays.toList()..sort(),
                startHour: _startHour,
                endHour: _endHour,
              ));
            },
            child: const Text('保存'),
          ),
        ],
      ),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: <Widget>[
          const Text('生效主题'),
          const SizedBox(height: 8),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: <Widget>[
              for (final HomeThemeEntry entry in themes)
                ChoiceChip(
                  label: Text(entry.name),
                  selected: _themeId == entry.id,
                  onSelected: (_) => setState(() => _themeId = entry.id),
                ),
            ],
          ),
          const SizedBox(height: 16),
          Row(
            children: <Widget>[
              const SizedBox(width: 64, child: Text('优先级')),
              IconButton(
                icon: const Icon(Icons.remove),
                onPressed: () => setState(() => _priority = (_priority - 1).clamp(-99, 99)),
              ),
              Text('$_priority'),
              IconButton(
                icon: const Icon(Icons.add),
                onPressed: () => setState(() => _priority = (_priority + 1).clamp(-99, 99)),
              ),
              const Text('（大者胜）'),
            ],
          ),
          TextField(
            controller: _config,
            decoration: const InputDecoration(
                labelText: '接口包含（空=任意）', border: OutlineInputBorder()),
          ),
          const SizedBox(height: 12),
          TextField(
            controller: _site,
            decoration: const InputDecoration(
                labelText: '站源包含（空=任意）', border: OutlineInputBorder()),
          ),
          const SizedBox(height: 12),
          TextField(
            controller: _category,
            decoration: const InputDecoration(
                labelText: '分类包含（空=任意）', border: OutlineInputBorder()),
          ),
          _chips('方向', const <(String, String)>[
            ('any', '任意'),
            ('portrait', '竖屏'),
            ('landscape', '横屏'),
          ], _orientation, (String v) => _orientation = v),
          _chips('设备', const <(String, String)>[
            ('any', '任意'),
            ('phone', '手机'),
            ('tablet', '平板'),
            ('large', '大屏/TV'),
          ], _device, (String v) => _device = v),
          _chips('明暗', const <(String, String)>[
            ('any', '任意'),
            ('light', '浅色'),
            ('dark', '深色'),
          ], _brightness, (String v) => _brightness = v),
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 6),
            child: Row(
              children: <Widget>[
                const SizedBox(width: 64, child: Text('星期')),
                Expanded(
                  child: Wrap(
                    spacing: 8,
                    children: <Widget>[
                      for (int d = 1; d <= 7; d++)
                        FilterChip(
                          label: Text('周${'一二三四五六日'[d - 1]}'),
                          selected: _weekdays.contains(d),
                          onSelected: (bool on) => setState(() {
                            if (on) {
                              _weekdays.add(d);
                            } else {
                              _weekdays.remove(d);
                            }
                          }),
                        ),
                    ],
                  ),
                ),
              ],
            ),
          ),
          Row(
            children: <Widget>[
              const SizedBox(width: 64, child: Text('时段')),
              DropdownButton<int>(
                value: _startHour,
                items: <DropdownMenuItem<int>>[
                  const DropdownMenuItem<int>(value: -1, child: Text('任意')),
                  for (int h = 0; h < 24; h++)
                    DropdownMenuItem<int>(value: h, child: Text('$h:00')),
                ],
                onChanged: (int? v) => setState(() {
                  _startHour = v ?? -1;
                  // Half-set windows were silently ignored and an
                  // equal start/end never fires: keep the pair a
                  // real window (clearing either clears both).
                  if (_startHour < 0) {
                    _endHour = -1;
                  } else if (_endHour < 0 || _endHour == _startHour) {
                    _endHour = _startHour + 1;
                  }
                }),
              ),
              const Text(' 至 '),
              DropdownButton<int>(
                value: _endHour,
                items: <DropdownMenuItem<int>>[
                  const DropdownMenuItem<int>(value: -1, child: Text('任意')),
                  for (int h = 1; h <= 24; h++)
                    DropdownMenuItem<int>(value: h, child: Text('$h:00')),
                ],
                onChanged: (int? v) => setState(() {
                  _endHour = v ?? -1;
                  if (_endHour < 0) {
                    _startHour = -1;
                  } else if (_startHour < 0) {
                    _startHour = _endHour - 1;
                  } else if (_endHour == _startHour) {
                    _endHour = _startHour + 1;
                  }
                }),
              ),
            ],
          ),
        ],
      ),
    );
  }
}
