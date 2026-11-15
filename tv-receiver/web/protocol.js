(function (root, factory) {
  if (typeof module === 'object' && module.exports) {
    module.exports = factory();
  } else {
    root.ThorProtocol = factory();
  }
})(typeof self !== 'undefined' ? self : this, function () {
  var TYPE_CONFIG = 0;
  var TYPE_KEY = 1;
  var TYPE_DELTA = 2;
  var TYPE_AUDIO = 3;
  var TYPE_AUDIO_CONFIG = 4;
  var HEADER_BYTES = 9;
  var CONFIG_HEADER_BYTES = 4;
  var AUDIO_CONFIG_BYTES = 6;
  var TWO_POW_32 = 4294967296;

  var NAL_SPS = 7;
  var NAL_PPS = 8;
  var NAL_AUD = 9;

  function parseMessage(bytes) {
    if (bytes.length < HEADER_BYTES) {
      throw new Error('mensagem curta demais: ' + bytes.length);
    }
    var view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    var type = bytes[0];
    var ptsMicros = view.getUint32(1) * TWO_POW_32 + view.getUint32(5);
    var body = bytes.subarray(HEADER_BYTES);

    if (type === TYPE_CONFIG) {
      if (body.length < CONFIG_HEADER_BYTES) {
        throw new Error('config curta demais');
      }
      var bodyView = new DataView(body.buffer, body.byteOffset, body.byteLength);
      return {
        type: type,
        ptsMicros: ptsMicros,
        width: bodyView.getUint16(0),
        height: bodyView.getUint16(2),
        payload: body.subarray(CONFIG_HEADER_BYTES)
      };
    }

    if (type === TYPE_AUDIO_CONFIG) {
      if (body.length < AUDIO_CONFIG_BYTES) {
        throw new Error('config de audio curta demais');
      }
      var audioView = new DataView(body.buffer, body.byteOffset, body.byteLength);
      return {
        type: type,
        ptsMicros: ptsMicros,
        sampleRate: audioView.getUint32(0),
        channels: body[4],
        format: body[5]
      };
    }

    return { type: type, ptsMicros: ptsMicros, payload: body };
  }

  function isVideo(type) {
    return type === TYPE_CONFIG || type === TYPE_KEY || type === TYPE_DELTA;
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

  function isParameterOrDelimiter(nal) {
    var type = nalType(nal);
    return type === NAL_SPS || type === NAL_PPS || type === NAL_AUD;
  }

  function findNal(nals, type) {
    for (var index = 0; index < nals.length; index++) {
      if (nalType(nals[index]) === type) {
        return nals[index];
      }
    }
    return null;
  }

  function toLengthPrefixed(nals) {
    var kept = nals.filter(function (nal) {
      return !isParameterOrDelimiter(nal);
    });
    var total = 0;
    kept.forEach(function (nal) {
      total += 4 + nal.length;
    });
    var out = new Uint8Array(total);
    var view = new DataView(out.buffer);
    var offset = 0;
    kept.forEach(function (nal) {
      view.setUint32(offset, nal.length);
      out.set(nal, offset + 4);
      offset += 4 + nal.length;
    });
    return out;
  }

  return {
    TYPE_CONFIG: TYPE_CONFIG,
    TYPE_KEY: TYPE_KEY,
    TYPE_DELTA: TYPE_DELTA,
    TYPE_AUDIO: TYPE_AUDIO,
    TYPE_AUDIO_CONFIG: TYPE_AUDIO_CONFIG,
    AUDIO_FORMAT_PCM_S16LE: 1,
    isVideo: isVideo,
    NAL_SPS: NAL_SPS,
    NAL_PPS: NAL_PPS,
    parseMessage: parseMessage,
    encodeMessage: encodeMessage,
    splitAnnexB: splitAnnexB,
    findNal: findNal,
    toLengthPrefixed: toLengthPrefixed
  };
});
