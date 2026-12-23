package com.fongmi.vodplus.module;
// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public final class ExternalResult {
    public final int resultCode;
    public final android.content.Intent data;
    public ExternalResult(int resultCode, android.content.Intent data) { this.resultCode=resultCode; this.data=data; }
}
