(function (root, factory) {
  if (typeof module === 'object' && module.exports) {
    module.exports = factory();
  } else {
    root.ThorLive = factory();
  }
})(typeof self !== 'undefined' ? self : this, function () {
  var RATE_NORMAL = 1;
  var RATE_GENTLE = 1.05;
  var RATE_FAST = 1.15;
  var RATE_FASTEST = 1.2;

  var GENTLE_EXCESS_SECONDS = 0.02;
  var FAST_EXCESS_SECONDS = 0.08;
  var FASTEST_EXCESS_SECONDS = 0.2;
  var SEEK_LAG_SECONDS = 1;

  var MIN_TARGET_SECONDS = 0.03;
  var START_TARGET_SECONDS = 0.05;
  var MAX_TARGET_SECONDS = 0.15;
  var TARGET_STEP_UP_SECONDS = 0.02;
  var TARGET_STEP_DOWN_SECONDS = 0.01;
  var CALM_BEFORE_LOWERING_MS = 5000;
  var MAX_JITTER_STALL_MS = 300;
  var SETTLE_AFTER_SEEK_MS = 1000;

  function isJitterStall(stallMs, msSinceSeek, playedBefore) {
    return playedBefore && stallMs <= MAX_JITTER_STALL_MS && msSinceSeek > SETTLE_AFTER_SEEK_MS;
  }

  var MAX_PENDING_FRAMES = 10;
  var KEEP_BEHIND_SECONDS = 1;
  var MIN_TRIM_SECONDS = 1;

  function catchUpSpeedFor(lagSeconds, targetSeconds, currentSpeed) {
    var excess = lagSeconds - targetSeconds;
    if (excess > FASTEST_EXCESS_SECONDS) {
      return RATE_FASTEST;
    }
    if (excess > FAST_EXCESS_SECONDS) {
      return RATE_FAST;
    }
    if (excess > GENTLE_EXCESS_SECONDS) {
      return RATE_GENTLE;
    }
    if (excess <= 0) {
      return RATE_NORMAL;
    }
    return currentSpeed;
  }

  function createLatencyTarget() {
    var target = START_TARGET_SECONDS;
    var lastChangeMs = null;

    function onStall(nowMs) {
      target = Math.min(MAX_TARGET_SECONDS, target + TARGET_STEP_UP_SECONDS);
      lastChangeMs = nowMs;
    }

    function current(nowMs) {
      if (lastChangeMs === null) {
        lastChangeMs = nowMs;
      }
      if (nowMs - lastChangeMs >= CALM_BEFORE_LOWERING_MS && target > MIN_TARGET_SECONDS) {
        target = Math.max(MIN_TARGET_SECONDS, target - TARGET_STEP_DOWN_SECONDS);
        lastChangeMs = nowMs;
      }
      return target;
    }

    return { onStall: onStall, current: current };
  }

  function seekTarget(lagSeconds, currentTime, bufferedEnd, keyTimes) {
    if (lagSeconds <= SEEK_LAG_SECONDS) {
      return null;
    }
    var target = null;
    keyTimes.forEach(function (time) {
      if (time > currentTime && time <= bufferedEnd) {
        target = time;
      }
    });
    return target;
  }

  function latestKeyAtOrBefore(keyTimes, limit) {
    var found = null;
    keyTimes.forEach(function (time) {
      if (time <= limit) {
        found = time;
      }
    });
    return found;
  }

  var MAX_GAP_JUMP_SECONDS = 2;
  var GAP_JUMP_NUDGE_SECONDS = 0.001;

  function gapJumpTarget(ranges, currentTime) {
    for (var index = 0; index < ranges.length; index++) {
      var start = ranges[index][0];
      var end = ranges[index][1];
      if (currentTime >= start && currentTime < end) {
        return null;
      }
      if (start > currentTime && start - currentTime <= MAX_GAP_JUMP_SECONDS) {
        return start + GAP_JUMP_NUDGE_SECONDS;
      }
    }
    return null;
  }

  function trimEnd(keyTimes, currentTime, bufferedStart) {
    var key = latestKeyAtOrBefore(keyTimes, currentTime - KEEP_BEHIND_SECONDS);
    if (key === null || key - bufferedStart < MIN_TRIM_SECONDS) {
      return null;
    }
    return key;
  }

  function keysFrom(keyTimes, time) {
    return keyTimes.filter(function (key) {
      return key >= time;
    });
  }

  function dropStaleFrames(frames, limit) {
    var max = limit === undefined ? MAX_PENDING_FRAMES : limit;
    if (frames.length <= max) {
      return { kept: frames, dropped: 0 };
    }
    var lastKey = -1;
    frames.forEach(function (frame, index) {
      if (frame.isKey) {
        lastKey = index;
      }
    });
    if (lastKey <= 0) {
      return { kept: frames, dropped: 0 };
    }
    return { kept: frames.slice(lastKey), dropped: lastKey };
  }

  function concatBytes(parts) {
    if (parts.length === 1) {
      return parts[0];
    }
    var total = 0;
    parts.forEach(function (part) {
      total += part.length;
    });
    var out = new Uint8Array(total);
    var offset = 0;
    parts.forEach(function (part) {
      out.set(part, offset);
      offset += part.length;
    });
    return out;
  }

  function describeBrowser(userAgent) {
    var parts = [];
    var tizen = /Tizen\s*([\d.]+)/.exec(userAgent);
    var samsung = /SamsungBrowser\/([\d.]+)/.exec(userAgent);
    var chrome = /Chrom(?:e|ium)\/(\d+)/.exec(userAgent);
    if (tizen) {
      parts.push('Tizen ' + tizen[1]);
    }
    if (samsung) {
      parts.push('SamsungBrowser ' + samsung[1]);
    }
    if (chrome) {
      parts.push('Chrome ' + chrome[1]);
    }
    return parts.length > 0 ? parts.join(' ') : 'navegador desconhecido';
  }

  function yesNo(value) {
    return value ? 'sim' : 'nao';
  }

  function describeArrival(stats) {
    if (!stats.arrival) {
      return 'chegada ?';
    }
    return 'chegada ' + Math.round(stats.arrival.average) + '/' + Math.round(stats.arrival.max) + ' ms';
  }

  function buildReport(stats, environment) {
    if (stats.mode === 'webrtc') {
      var rtcSummary = [
        stats.rtcSummary || 'webrtc sem dados',
        describeBrowser(environment.userAgent)
      ].join(' | ');
      return rtcSummary + '\n' + JSON.stringify({ stats: stats, environment: environment });
    }
    var summary = [
      describeArrival(stats),
      'buffer ' + Math.round(stats.lag * 1000) + '/' + Math.round(stats.target * 1000) + ' ms',
      'ritmo ' + stats.rate.toFixed(2) + 'x',
      'reproducao ' + (typeof stats.playback === 'number' ? stats.playback.toFixed(2) + 'x' : '?'),
      Math.round(stats.bytesPerSecond * 8 / 1000) + ' kbps',
      'travadas ' + stats.stalls,
      'saltos ' + stats.seeks,
      'buracos ' + (stats.gapJumps || 0) + ' (trechos ' + (stats.ranges || 0) + ')',
      'descartes ' + stats.tvDrops,
      'perdidos ' + stats.decoderDropped,
      describeBrowser(environment.userAgent),
      'WebRTC ' + yesNo(environment.webrtc),
      'WebCodecs ' + yesNo(environment.webcodecs)
    ].concat(stats.fallback ? ['webrtc desligado: ' + stats.fallback] : []).join(' | ');
    return summary + '\n' + JSON.stringify({ stats: stats, environment: environment });
  }

  function parseControl(text) {
    var parsed;
    try {
      parsed = JSON.parse(text);
    } catch (error) {
      return null;
    }
    if (!parsed || typeof parsed !== 'object') {
      return null;
    }
    var control = {};
    if (typeof parsed.showStats === 'boolean') {
      control.showStats = parsed.showStats;
    }
    if (typeof parsed.pageVersion === 'string' && parsed.pageVersion.length > 0) {
      control.pageVersion = parsed.pageVersion;
    }
    if (typeof parsed.sync === 'number' && typeof parsed.thorMicros === 'number') {
      control.sync = parsed.sync;
      control.thorMicros = parsed.thorMicros;
    }
    return control;
  }

  var SYNC_SAMPLES = 8;

  function createClockSync() {
    var samples = [];

    function request(nowMs) {
      return JSON.stringify({ sync: Math.round(nowMs * 1000) / 1000 });
    }

    function accept(sentMs, thorMicros, nowMs) {
      var roundTrip = nowMs - sentMs;
      if (roundTrip < 0) {
        return;
      }
      samples.push({ roundTrip: roundTrip, offsetMs: thorMicros / 1000 - (sentMs + roundTrip / 2) });
      if (samples.length > SYNC_SAMPLES) {
        samples.shift();
      }
    }

    function best() {
      var chosen = null;
      samples.forEach(function (sample) {
        if (!chosen || sample.roundTrip < chosen.roundTrip) {
          chosen = sample;
        }
      });
      return chosen;
    }

    function thorNowMs(nowMs) {
      var sample = best();
      return sample ? nowMs + sample.offsetMs : null;
    }

    function roundTripMs() {
      var sample = best();
      return sample ? sample.roundTrip : null;
    }

    return { request: request, accept: accept, thorNowMs: thorNowMs, roundTripMs: roundTripMs };
  }

  var PLAYBACK_WINDOW_MS = 2000;

  function createPlaybackMeter() {
    var samples = [];

    function record(nowMs, mediaSeconds) {
      samples.push({ at: nowMs, media: mediaSeconds });
      while (samples.length > 2 && nowMs - samples[0].at > PLAYBACK_WINDOW_MS) {
        samples.shift();
      }
    }

    function speed() {
      if (samples.length < 2) {
        return null;
      }
      var first = samples[0];
      var last = samples[samples.length - 1];
      var elapsed = last.at - first.at;
      if (elapsed <= 0) {
        return null;
      }
      return (last.media - first.media) * 1000 / elapsed;
    }

    function reset() {
      samples = [];
    }

    return { record: record, speed: speed, reset: reset };
  }

  var LATENCY_SAMPLES = 120;

  function createLatencyWindow() {
    var samples = [];

    function record(ms) {
      samples.push(ms);
      if (samples.length > LATENCY_SAMPLES) {
        samples.shift();
      }
    }

    function summary() {
      if (samples.length === 0) {
        return null;
      }
      var total = 0;
      var max = samples[0];
      samples.forEach(function (value) {
        total += value;
        max = Math.max(max, value);
      });
      return { average: total / samples.length, max: max };
    }

    return { record: record, summary: summary };
  }

  return {
    parseControl: parseControl,
    createClockSync: createClockSync,
    createLatencyWindow: createLatencyWindow,
    createPlaybackMeter: createPlaybackMeter,
    describeArrival: describeArrival,
    describeBrowser: describeBrowser,
    yesNo: yesNo,
    buildReport: buildReport,
    RATE_NORMAL: RATE_NORMAL,
    RATE_GENTLE: RATE_GENTLE,
    RATE_FAST: RATE_FAST,
    RATE_FASTEST: RATE_FASTEST,
    MAX_PENDING_FRAMES: MAX_PENDING_FRAMES,
    catchUpSpeedFor: catchUpSpeedFor,
    isJitterStall: isJitterStall,
    createLatencyTarget: createLatencyTarget,
    seekTarget: seekTarget,
    gapJumpTarget: gapJumpTarget,
    trimEnd: trimEnd,
    keysFrom: keysFrom,
    dropStaleFrames: dropStaleFrames,
    concatBytes: concatBytes
  };
});
