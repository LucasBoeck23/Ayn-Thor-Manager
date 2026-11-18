(function (root, factory) {
  if (typeof module === 'object' && module.exports) {
    module.exports = factory();
  } else {
    root.ThorProtocol = factory();
  }
})(typeof self !== 'undefined' ? self : this, function () {
  const TYPE_CONFIG = 0;
  const TYPE_KEY = 1;
  const TYPE_DELTA = 2;
  const TYPE_AUDIO = 3;
  const TYPE_AUDIO_CONFIG = 4;
  const HEADER_BYTES = 9;
  const CONFIG_HEADER_BYTES = 4;
  const AUDIO_FORMAT_PCM_S16LE = 1;
  const TWO_POW_32 = 4294967296;
  const NAL_SPS = 7;

  function parseMessage(bytes) {
    var view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    var type = bytes[0];
    var ptsMicros = view.getUint32(1) * TWO_POW_32 + view.getUint32(5);
    var body = bytes.subarray(HEADER_BYTES);

    if (type === TYPE_CONFIG) {
      return {
        type: type,
        ptsMicros: ptsMicros,
        width: view.getUint16(HEADER_BYTES),
        height: view.getUint16(HEADER_BYTES + 2),
        payload: body.subarray(CONFIG_HEADER_BYTES)
      };
    }

    if (type === TYPE_AUDIO_CONFIG) {
      return {
        type: type,
        ptsMicros: ptsMicros,
        sampleRate: view.getUint32(HEADER_BYTES),
        channels: body[4],
        format: body[5]
      };
    }

    return { type: type, ptsMicros: ptsMicros, payload: body };
  }

  function encodeMessage(type, ptsMicros, payload, width, height) {
    var extra = type === TYPE_CONFIG ? CONFIG_HEADER_BYTES : 0;
    var out = new Uint8Array(HEADER_BYTES + extra + payload.length);
    var view = new DataView(out.buffer);
    out[0] = type;
    view.setUint32(1, Math.floor(ptsMicros / TWO_POW_32));
    view.setUint32(5, ptsMicros % TWO_POW_32);
    if (type === TYPE_CONFIG) {
      view.setUint16(HEADER_BYTES, width);
      view.setUint16(HEADER_BYTES + 2, height);
    }
    out.set(payload, HEADER_BYTES + extra);
    return out;
  }

  function splitAnnexB(bytes) {
    var nals = [];
    var starts = findStartCodes(bytes);
    for (var index = 0; index < starts.length; index++) {
      var begin = starts[index].end;
      var end = index + 1 < starts.length ? starts[index + 1].begin : bytes.length;
      if (end > begin) {
        nals.push(bytes.subarray(begin, end));
      }
    }
    return nals;
  }

  function findStartCodes(bytes) {
    var found = [];
    var position = 0;
    while (position + 2 < bytes.length) {
      if (bytes[position] === 0 && bytes[position + 1] === 0 && bytes[position + 2] === 1) {
        var begin = position > 0 && bytes[position - 1] === 0 ? position - 1 : position;
        found.push({ begin: begin, end: position + 3 });
        position += 3;
      } else {
        position += 1;
      }
    }
    return found;
  }

  function nalType(nal) {
    return nal[0] & 0x1f;
  }

  function findNal(nals, type) {
    for (var index = 0; index < nals.length; index++) {
      if (nalType(nals[index]) === type) {
        return nals[index];
      }
    }
    return null;
  }

  return {
    TYPE_CONFIG: TYPE_CONFIG,
    TYPE_KEY: TYPE_KEY,
    TYPE_DELTA: TYPE_DELTA,
    TYPE_AUDIO: TYPE_AUDIO,
    TYPE_AUDIO_CONFIG: TYPE_AUDIO_CONFIG,
    AUDIO_FORMAT_PCM_S16LE: AUDIO_FORMAT_PCM_S16LE,
    NAL_SPS: NAL_SPS,
    parseMessage: parseMessage,
    encodeMessage: encodeMessage,
    splitAnnexB: splitAnnexB,
    findNal: findNal
  };
});
