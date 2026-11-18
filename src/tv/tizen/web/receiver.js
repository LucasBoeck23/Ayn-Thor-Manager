(function (root, factory) {
  if (typeof module === 'object' && module.exports) {
    module.exports = factory(require('./protocol.js'));
  } else {
    root.ThorAppReceiver = factory(root.ThorProtocol);
  }
})(typeof self !== 'undefined' ? self : this, function (Protocol) {
  var CAPABILITY_EMSS = 1;
  var CAPABILITY_ULTRA_LOW_LATENCY = 2;
  var CAPABILITY_DECODING_MODE = 4;
  var CAPABILITY_LEGACY_EMSS = 8;

  var STATE_NAMES = ['parado', 'ligando', 'abrindo', 'tocando', 'falhou'];
  var NO_AUDIO = { sampleRate: 0, channels: 0 };
  var BROWSER_PARTS = [
    { label: 'Tizen ', pattern: /Tizen\s*([\d.]+)/ },
    { label: 'SamsungBrowser ', pattern: /SamsungBrowser\/([\d.]+)/ },
    { label: 'Chrome ', pattern: /Chrom(?:e|ium)\/(\d+)/ }
  ];

  function attempt(action, fallback) {
    try {
      return action();
    } catch (error) {
      return fallback;
    }
  }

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
      awaitKeyFrame: awaitKeyFrame,
      restartTimeline: restartTimeline,
      current: function () { return config; }
    };
  }

  function usableAudio(message) {
    var usable = message.format === Protocol.AUDIO_FORMAT_PCM_S16LE &&
      message.sampleRate > 0 && (message.channels === 1 || message.channels === 2);
    return usable ? { sampleRate: message.sampleRate, channels: message.channels } : NO_AUDIO;
  }

  function sameAudio(first, second) {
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

    function place(size) {
      if (size > capacity) {
        throw new RangeError('pacote maior que o anel: ' + size);
      }
      if (next + size > capacity) {
        next = 0;
      }
      var offset = next;
      next += size;
      return offset;
    }

    return { place: place };
  }

  function describeBrowser(userAgent) {
    var parts = BROWSER_PARTS.map(function (part) {
      var found = part.pattern.exec(userAgent);
      return found ? part.label + found[1] : null;
    }).filter(Boolean);
    return parts.length > 0 ? parts.join(' ') : 'navegador desconhecido';
  }

  function stateName(state) {
    return STATE_NAMES[state] || 'desconhecido';
  }

  function buildReport(status) {
    var summary = [
      'app tizen',
      stateName(status.state) + (status.detail ? ' (' + status.detail + ')' : ''),
      describeCapabilities(status.capabilities),
      status.size || '?',
      'quadros ' + status.frames,
      'aceitos ' + status.appended,
      'recusados ' + status.rejected,
      status.audio ? 'audio ' + (status.audioAppended || 0) + '/' + (status.audioRejected || 0) : 'sem audio',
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
    NO_AUDIO: NO_AUDIO,
    attempt: attempt,
    usableAudio: usableAudio,
    createPacketRing: createPacketRing,
    describeBrowser: describeBrowser,
    sameAudio: sameAudio,
    candidateHosts: candidateHosts,
    fillMissingWasmPlayerApi: fillMissingWasmPlayerApi,
    buildReport: buildReport
  };
});
