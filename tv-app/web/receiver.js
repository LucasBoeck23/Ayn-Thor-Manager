(function (root, factory) {
  if (typeof module === 'object' && module.exports) {
    module.exports = factory(require('../../tv-receiver/web/protocol.js'));
  } else {
    root.ThorAppReceiver = factory(root.ThorProtocol);
  }
})(typeof self !== 'undefined' ? self : this, function (Protocol) {
  var CAPABILITY_EMSS = 1;
  var CAPABILITY_ULTRA_LOW_LATENCY = 2;
  var CAPABILITY_DECODING_MODE = 4;
  var CAPABILITY_LEGACY_EMSS = 8;

  var STATE_NAMES = ['parado', 'ligando', 'abrindo', 'tocando', 'falhou'];

  function hex(value) {
    return (value < 16 ? '0' : '') + value.toString(16).toUpperCase();
  }

  function codecFromParameterSets(parameterSets) {
    var sps = Protocol.findNal(Protocol.splitAnnexB(parameterSets), Protocol.NAL_SPS);
    if (!sps || sps.length < 4) {
      return null;
    }
    return 'avc1.' + hex(sps[1]) + hex(sps[2]) + hex(sps[3]);
  }

  function concatBytes(first, second) {
    var out = new Uint8Array(first.length + second.length);
    out.set(first, 0);
    out.set(second, first.length);
    return out;
  }

  function createFrameAssembler() {
    var config = null;
    var firstPtsMicros = null;
    var awaitingKey = true;

    function onConfig(message) {
      var codec = codecFromParameterSets(message.payload);
      if (!codec) {
        return null;
      }
      var changed = !config || config.width !== message.width || config.height !== message.height || config.codec !== codec;
      config = { width: message.width, height: message.height, codec: codec, parameterSets: message.payload };
      awaitingKey = true;
      return { config: config, changed: changed };
    }

    function onFrame(message) {
      if (!config) {
        return null;
      }
      var isKey = message.type === Protocol.TYPE_KEY;
      if (awaitingKey) {
        if (!isKey) {
          return null;
        }
        awaitingKey = false;
        if (firstPtsMicros === null) {
          firstPtsMicros = message.ptsMicros;
        }
      }
      return {
        bytes: isKey ? concatBytes(config.parameterSets, message.payload) : message.payload,
        isKey: isKey,
        ptsSeconds: Math.max(0, message.ptsMicros - firstPtsMicros) / 1000000
      };
    }

    function onAudio(message) {
      if (firstPtsMicros === null || message.ptsMicros < firstPtsMicros) {
        return null;
      }
      return { bytes: message.payload, ptsSeconds: (message.ptsMicros - firstPtsMicros) / 1000000 };
    }

    function reconnected() {
      awaitingKey = true;
    }

    function awaitKeyFrame() {
      awaitingKey = true;
    }

    function restartTimeline() {
      firstPtsMicros = null;
      awaitingKey = true;
    }

    return {
      onConfig: onConfig,
      onFrame: onFrame,
      onAudio: onAudio,
      reconnected: reconnected,
      awaitKeyFrame: awaitKeyFrame,
      restartTimeline: restartTimeline,
      current: function () { return config; }
    };
  }

  function usableAudio(message) {
    if (!message || message.format !== Protocol.AUDIO_FORMAT_PCM_S16LE) {
      return null;
    }
    if (message.sampleRate <= 0 || (message.channels !== 1 && message.channels !== 2)) {
      return null;
    }
    return { sampleRate: message.sampleRate, channels: message.channels };
  }

  function sameAudio(first, second) {
    if (!first || !second) {
      return first === second;
    }
    return first.sampleRate === second.sampleRate && first.channels === second.channels;
  }

  function candidateHosts(gateway, saved) {
    var hosts = [];
    [gateway, saved].forEach(function (host) {
      if (typeof host === 'string' && host.length > 0 && host !== '0.0.0.0' && hosts.indexOf(host) === -1) {
        hosts.push(host);
      }
    });
    return hosts;
  }

  function describeCapabilities(flags) {
    return [
      'WASM Player ' + (flags & CAPABILITY_EMSS ? 'sim' : flags & CAPABILITY_LEGACY_EMSS ? 'legado' : 'nao'),
      'latencia ultra baixa ' + (flags & CAPABILITY_ULTRA_LOW_LATENCY ? 'sim' : 'nao'),
      'escolha de decoder ' + (flags & CAPABILITY_DECODING_MODE ? 'sim' : 'nao')
    ].join(' | ');
  }

  function wasmPlayerApiFor(wasm) {
    var track = wasm.ElementaryMediaTrack;
    var hasSessionId = Boolean(track && track.prototype && Object.prototype.hasOwnProperty.call(track.prototype, 'sessionId'));
    return hasSessionId
      ? { name: 'ElementaryMediaStreamSource', version: '0.9', apiLevels: [1], features: ['base-emss'] }
      : { name: 'ElementaryMediaStreamSource', version: '0.1', apiLevels: [0], features: ['legacy-emss'] };
  }

  function fillMissingWasmPlayerApi(wasm) {
    if (!wasm || typeof wasm.ElementaryMediaStreamSource !== 'function') {
      return 'sem player';
    }
    var listed = wasm.availableApis;
    if (listed && listed.some && listed.some(function (api) { return api && api.name === 'ElementaryMediaStreamSource'; })) {
      return 'lista da TV';
    }
    var api = wasmPlayerApiFor(wasm);
    var filled = (listed && listed.slice ? listed.slice() : []).concat([api]);
    try {
      Object.defineProperty(wasm, 'availableApis', { value: filled, configurable: true });
    } catch (error) {
      return 'nao deu para completar: ' + error.message;
    }
    return wasm.availableApis === filled ? 'completada ' + api.version : 'ignorada pela TV';
  }

  function createPacketRing(capacity) {
    var next = 0;
    var wraps = 0;

    function place(size) {
      if (size <= 0 || size > capacity) {
        return -1;
      }
      if (next + size > capacity) {
        next = 0;
        wraps += 1;
      }
      var offset = next;
      next += size;
      return offset;
    }

    return {
      place: place,
      wraps: function () { return wraps; }
    };
  }

  function playbackLag(lastPtsSeconds, currentSeconds) {
    if (typeof lastPtsSeconds !== 'number' || typeof currentSeconds !== 'number' || !isFinite(currentSeconds)) {
      return null;
    }
    return Math.round((lastPtsSeconds - currentSeconds) * 1000);
  }

  var STUCK_EXCESS_MS = 4000;

  function createStuckWatch(options) {
    var settings = options || {};
    var limitMs = settings.limitMs || STUCK_EXCESS_MS;
    var floorMs = null;
    var stuckSince = null;

    function update(staleMs, nowMs) {
      if (typeof staleMs !== 'number') {
        return;
      }
      if (floorMs === null || staleMs < floorMs) {
        floorMs = staleMs;
      }
      if (staleMs - floorMs <= limitMs) {
        stuckSince = null;
      } else if (stuckSince === null) {
        stuckSince = nowMs;
      }
    }

    function stuckForMs(nowMs) {
      return stuckSince === null ? 0 : nowMs - stuckSince;
    }

    function reset() {
      floorMs = null;
      stuckSince = null;
    }

    return { update: update, stuckForMs: stuckForMs, reset: reset };
  }

  function describeGamepads(list) {
    var pads = [];
    for (var index = 0; list && index < list.length; index++) {
      var pad = list[index];
      if (!pad) {
        continue;
      }
      var pressed = [];
      for (var button = 0; button < pad.buttons.length; button++) {
        if (pad.buttons[button] && pad.buttons[button].pressed) {
          pressed.push(button);
        }
      }
      pads.push({
        index: pad.index,
        id: String(pad.id).slice(0, 80),
        mapping: pad.mapping || '',
        buttons: pad.buttons.length,
        axes: Array.prototype.map.call(pad.axes, function (value) {
          return Math.round(value * 100) / 100;
        }),
        pressed: pressed
      });
    }
    return pads;
  }

  function stateName(state) {
    return STATE_NAMES[state] || 'desconhecido';
  }

  function buildReport(status) {
    var arrival = status.arrival
      ? 'chegada ' + Math.round(status.arrival.average) + '/' + Math.round(status.arrival.max) + ' ms'
      : 'chegada ?';
    var summary = [
      'app tizen',
      stateName(status.state) + (status.detail ? ' (' + status.detail + ')' : ''),
      describeCapabilities(status.capabilities),
      status.size || '?',
      arrival,
      'quadros ' + status.frames,
      'aceitos ' + status.appended,
      'recusados ' + status.rejected,
      status.audio ? 'audio ' + (status.audioAppended || 0) + '/' + (status.audioRejected || 0) : 'sem audio',
      'controles ' + (status.gamepads ? status.gamepads.length : 0),
      Math.round(status.kbps) + ' kbps'
    ].join(' | ');
    return summary + '\n' + JSON.stringify(status);
  }

  return {
    CAPABILITY_EMSS: CAPABILITY_EMSS,
    CAPABILITY_ULTRA_LOW_LATENCY: CAPABILITY_ULTRA_LOW_LATENCY,
    CAPABILITY_DECODING_MODE: CAPABILITY_DECODING_MODE,
    CAPABILITY_LEGACY_EMSS: CAPABILITY_LEGACY_EMSS,
    hasWasmPlayer: function (flags) {
      return Boolean(flags & (CAPABILITY_EMSS | CAPABILITY_LEGACY_EMSS));
    },
    codecFromParameterSets: codecFromParameterSets,
    createFrameAssembler: createFrameAssembler,
    usableAudio: usableAudio,
    createPacketRing: createPacketRing,
    playbackLag: playbackLag,
    createStuckWatch: createStuckWatch,
    describeGamepads: describeGamepads,
    sameAudio: sameAudio,
    candidateHosts: candidateHosts,
    describeCapabilities: describeCapabilities,
    stateName: stateName,
    fillMissingWasmPlayerApi: fillMissingWasmPlayerApi,
    buildReport: buildReport
  };
});
