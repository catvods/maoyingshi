package com.github.maoyingshi.osc.tv.module;

/**
 * 模块不可用（未安装 / 已关闭 / 已损坏 / 已过期）的明确提示异常。
 *
 * <p>此前四种状态都报同一句「模块未安装，请到模块里面下载」：用户关了开关
 * 还被叫去下载、模块损坏也看不出来。现按状态分别提示，UI 侧
 * {@link ModulePrompt} 凭 {@link #definition} 与 {@link #state} 弹可点击
 * 直达模块页的对话框（去下载 / 去开启 / 去重新下载），异常 message 本身
 * 也是中文完整句，落到 toast/错误页时同样可读。
 */
public final class ModuleUnavailableException extends ModuleNotInstalledException {

    /** 不可用原因，与模块页状态一一对应。 */
    public enum State {
        NOT_INSTALLED,
        DISABLED,
        CORRUPT,
        OUTDATED
    }

    public final ModuleDefinition definition;
    public final State state;
    /** 损坏/过期的具体原因（清单缺失、缺 SONAME、文件大小不符…），可为 null。
     *  弹窗与 toast/错误页都带上，不再只说「已损坏」让用户无从判断。 */
    public final String reason;

    public ModuleUnavailableException(ModuleDefinition definition, State state) {
        this(definition, state, null, null);
    }

    public ModuleUnavailableException(ModuleDefinition definition, State state, Throwable cause) {
        this(definition, state, null, cause);
    }

    public ModuleUnavailableException(ModuleDefinition definition, State state,
                                      String reason, Throwable cause) {
        super(definition, message(definition, state, reason), cause);
        this.definition = definition;
        this.state = state;
        this.reason = reason;
    }

    /** 状态对应的中文提示（与 ModulePrompt 对话框文案同义）。 */
    public static String message(ModuleDefinition definition, State state) {
        return message(definition, state, null);
    }

    public static String message(ModuleDefinition definition, State state, String reason) {
        String name = definition == null ? "组件" : definition.displayName;
        String base = switch (state) {
            case DISABLED -> name + " 组件已关闭，请到组件里面打开 " + name + " 开关";
            case CORRUPT -> name + " 组件已损坏，请到组件里面重新下载 " + name;
            case OUTDATED -> name + " 组件已过期，请到组件里面重新下载 " + name;
            default -> name + " 组件未安装，请到组件里面下载 " + name;
        };
        if (reason != null && !reason.isEmpty()
                && (state == State.CORRUPT || state == State.OUTDATED)) {
            return base + "（原因：" + reason + "）";
        }
        return base;
    }
}
