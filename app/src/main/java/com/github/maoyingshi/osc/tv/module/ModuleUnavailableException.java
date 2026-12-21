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

    public ModuleUnavailableException(ModuleDefinition definition, State state) {
        super(definition, message(definition, state), null);
        this.definition = definition;
        this.state = state;
    }

    public ModuleUnavailableException(ModuleDefinition definition, State state, Throwable cause) {
        super(definition, message(definition, state), cause);
        this.definition = definition;
        this.state = state;
    }

    /** 状态对应的中文提示（与 ModulePrompt 对话框文案同义）。 */
    public static String message(ModuleDefinition definition, State state) {
        String name = definition == null ? "模块" : definition.displayName;
        return switch (state) {
            case DISABLED -> name + " 模块已关闭，请到模块里面打开 " + name + " 开关";
            case CORRUPT -> name + " 模块已损坏，请到模块里面重新下载 " + name;
            case OUTDATED -> name + " 模块已过期，请到模块里面重新下载 " + name;
            default -> name + " 模块未安装，请到模块里面下载 " + name;
        };
    }
}
