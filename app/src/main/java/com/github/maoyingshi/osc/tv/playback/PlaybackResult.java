package com.github.maoyingshi.osc.tv.playback;

import com.github.maoyingshi.osc.tv.bean.Result;

public record PlaybackResult<T>(T request, Result result) {
}
