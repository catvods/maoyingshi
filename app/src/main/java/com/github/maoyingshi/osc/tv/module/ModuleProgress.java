package com.github.maoyingshi.osc.tv.module;

/** 下载/安装进度与取消：调用方在工作线程跑，回调也在同一线程，UI 侧自行 post 到主线程。 */
public final class ModuleProgress {

    /** 已下载/已处理字节数，total <= 0 表示未知。 */
    public interface Listener {
        void onProgress(long done, long total);

        /** 当前下载阶段（代理 host / 直连、第几次尝试）：默认不关心，可不实现。 */
        default void onStage(Stage stage) {
        }
    }

    /** 下载当前走的线路与尝试次数（供界面显示“代理 gh-proxy.com · 重试 1/2”）。 */
    public static final class Stage {
        public enum Kind {
            /** 下载前并行测速选镜像中。 */
            PROBING,
            PROXY,
            DIRECT
        }

        public final Kind kind;
        /** 代理 host；直连时为 null。 */
        public final String host;
        /** 本 URL 第几次尝试（从 1 计；1 = 首次，>1 = 第 attempt-1 次重试）。 */
        public final int attempt;
        /** 本 URL 总尝试次数（1 + 重试次数）。 */
        public final int maxAttempts;

        public Stage(Kind kind, String host, int attempt, int maxAttempts) {
            this.kind = kind;
            this.host = host;
            this.attempt = attempt;
            this.maxAttempts = maxAttempts;
        }
    }

    /** 取消令牌：下载循环每块检查一次；取消后保留已下载的半截文件，下次可断点续传。 */
    public static final class CancellationToken {
        private volatile boolean cancelled;

        public void cancel() {
            cancelled = true;
        }

        public boolean isCancelled() {
            return cancelled;
        }
    }

    private ModuleProgress() {
    }
}
