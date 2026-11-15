(function (root, factory) {
  if (typeof module === 'object' && module.exports) {
    module.exports = factory(require('./protocol.js'));
  } else {
    root.ThorMp4 = factory(root.ThorProtocol);
  }
})(typeof self !== 'undefined' ? self : this, function (Protocol) {
  var TIMESCALE = 90000;
  var MICROS_TO_TICKS = TIMESCALE / 1000000;
  var DEFAULT_DURATION_TICKS = 1500;
  var MAX_DURATION_TICKS = 9000;
  var TRACK_ID = 1;
  var KEY_SAMPLE_FLAGS = 0x02000000;
  var DELTA_SAMPLE_FLAGS = 0x01010000;
  var TRUN_FLAGS = 0x000701;
  var TFHD_DEFAULT_BASE_IS_MOOF = 0x020000;
  var MDAT_HEADER_BYTES = 8;

  function ascii(text) {
    var out = new Uint8Array(text.length);
    for (var index = 0; index < text.length; index++) {
      out[index] = text.charCodeAt(index);
    }
    return out;
  }

  function u8() {
    return new Uint8Array(Array.prototype.slice.call(arguments));
  }

  function u16(value) {
    return u8((value >>> 8) & 0xff, value & 0xff);
  }

  function u32(value) {
    return u8((value >>> 24) & 0xff, (value >>> 16) & 0xff, (value >>> 8) & 0xff, value & 0xff);
  }

  function u64(value) {
    var high = Math.floor(value / 4294967296);
    var low = value % 4294967296;
    return concat([u32(high), u32(low)]);
  }

  function zeros(count) {
    return new Uint8Array(count);
  }

  function concat(parts) {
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

  function box(type, parts) {
    var body = concat(parts);
    return concat([u32(8 + body.length), ascii(type), body]);
  }

  function fullBox(type, version, flags, parts) {
    return box(type, [u8(version, (flags >>> 16) & 0xff, (flags >>> 8) & 0xff, flags & 0xff)].concat(parts));
  }

  var UNITY_MATRIX = concat([
    u32(0x00010000), u32(0), u32(0),
    u32(0), u32(0x00010000), u32(0),
    u32(0), u32(0), u32(0x40000000)
  ]);

  function ftyp() {
    return box('ftyp', [ascii('isom'), u32(512), ascii('isom'), ascii('iso6'), ascii('avc1'), ascii('mp41')]);
  }

  function mvhd() {
    return fullBox('mvhd', 0, 0, [
      u32(0), u32(0), u32(TIMESCALE), u32(0),
      u32(0x00010000), u16(0x0100), zeros(10),
      UNITY_MATRIX, zeros(24), u32(TRACK_ID + 1)
    ]);
  }

  function tkhd(width, height) {
    return fullBox('tkhd', 0, 3, [
      u32(0), u32(0), u32(TRACK_ID), u32(0), u32(0),
      zeros(8), u16(0), u16(0), u16(0), u16(0),
      UNITY_MATRIX, u32(width * 65536), u32(height * 65536)
    ]);
  }

  function mdhd() {
    return fullBox('mdhd', 0, 0, [u32(0), u32(0), u32(TIMESCALE), u32(0), u16(0x55c4), u16(0)]);
  }

  function hdlr() {
    return fullBox('hdlr', 0, 0, [u32(0), ascii('vide'), zeros(12), ascii('ThorVideo'), u8(0)]);
  }

  function vmhd() {
    return fullBox('vmhd', 0, 1, [u16(0), zeros(6)]);
  }

  function dinf() {
    var url = fullBox('url ', 0, 1, []);
    return box('dinf', [fullBox('dref', 0, 0, [u32(1), url])]);
  }

  var PROFILES_WITH_CHROMA_FIELDS = [100, 110, 122, 144];
  var CHROMA_420_8BIT_FIELDS = [0xfd, 0xf8, 0xf8, 0];

  function avcC(sps, pps) {
    var parts = [
      u8(1, sps[1], sps[2], sps[3], 0xff, 0xe1),
      u16(sps.length), sps,
      u8(1), u16(pps.length), pps
    ];
    if (PROFILES_WITH_CHROMA_FIELDS.indexOf(sps[1]) !== -1) {
      parts.push(new Uint8Array(CHROMA_420_8BIT_FIELDS));
    }
    return box('avcC', parts);
  }

  function avc1(width, height, sps, pps) {
    return box('avc1', [
      zeros(6), u16(1), zeros(16),
      u16(width), u16(height),
      u32(0x00480000), u32(0x00480000), u32(0), u16(1),
      zeros(32), u16(0x0018), u16(0xffff),
      avcC(sps, pps)
    ]);
  }

  function emptyTable(type, extra) {
    return fullBox(type, 0, 0, extra.concat([u32(0)]));
  }

  function stbl(width, height, sps, pps) {
    return box('stbl', [
      fullBox('stsd', 0, 0, [u32(1), avc1(width, height, sps, pps)]),
      emptyTable('stts', []),
      emptyTable('stsc', []),
      emptyTable('stsz', [u32(0)]),
      emptyTable('stco', [])
    ]);
  }

  function trex() {
    return fullBox('trex', 0, 0, [u32(TRACK_ID), u32(1), u32(0), u32(0), u32(0)]);
  }

  function createInitSegment(width, height, sps, pps) {
    var minf = box('minf', [vmhd(), dinf(), stbl(width, height, sps, pps)]);
    var mdia = box('mdia', [mdhd(), hdlr(), minf]);
    var trak = box('trak', [tkhd(width, height), mdia]);
    var moov = box('moov', [mvhd(), trak, box('mvex', [trex()])]);
    return concat([ftyp(), moov]);
  }

  function createFragment(sequence, decodeTicks, durationTicks, isKeyFrame, sample) {
    var flags = isKeyFrame ? KEY_SAMPLE_FLAGS : DELTA_SAMPLE_FLAGS;
    var buildMoof = function (dataOffset) {
      var traf = box('traf', [
        fullBox('tfhd', 0, TFHD_DEFAULT_BASE_IS_MOOF, [u32(TRACK_ID)]),
        fullBox('tfdt', 1, 0, [u64(decodeTicks)]),
        fullBox('trun', 0, TRUN_FLAGS, [u32(1), u32(dataOffset), u32(durationTicks), u32(sample.length), u32(flags)])
      ]);
      return box('moof', [fullBox('mfhd', 0, 0, [u32(sequence)]), traf]);
    };
    var moofSize = buildMoof(0).length;
    var moof = buildMoof(moofSize + MDAT_HEADER_BYTES);
    return concat([moof, box('mdat', [sample])]);
  }

  function codecString(sps) {
    var hex = function (value) {
      return (value < 16 ? '0' : '') + value.toString(16).toUpperCase();
    };
    return 'avc1.' + hex(sps[1]) + hex(sps[2]) + hex(sps[3]);
  }

  function createMuxer() {
    var configured = false;
    var sequence = 0;
    var started = false;
    var lastPts = 0;
    var nextDecodeTicks = 0;
    var speed = 1;

    function handleConfig(message) {
      var nals = Protocol.splitAnnexB(message.payload);
      var sps = Protocol.findNal(nals, Protocol.NAL_SPS);
      var pps = Protocol.findNal(nals, Protocol.NAL_PPS);
      if (!sps || !pps) {
        throw new Error('config sem SPS/PPS');
      }
      configured = true;
      sequence = 0;
      started = false;
      lastPts = 0;
      nextDecodeTicks = 0;
      return {
        kind: 'init',
        codec: codecString(sps),
        width: message.width,
        height: message.height,
        data: createInitSegment(message.width, message.height, sps, pps)
      };
    }

    function nextTiming(ptsMicros) {
      var durationTicks = DEFAULT_DURATION_TICKS;
      if (started) {
        var elapsedTicks = Math.round((ptsMicros - lastPts) * MICROS_TO_TICKS);
        durationTicks = Math.min(MAX_DURATION_TICKS, Math.max(1, elapsedTicks));
      }
      durationTicks = Math.max(1, Math.round(durationTicks / speed));
      started = true;
      lastPts = ptsMicros;
      var decodeTicks = nextDecodeTicks;
      nextDecodeTicks += durationTicks;
      return { decodeTicks: decodeTicks, durationTicks: durationTicks };
    }

    function handleFrame(message) {
      if (!configured) {
        return null;
      }
      var isKey = message.type === Protocol.TYPE_KEY;
      if (!started && !isKey) {
        return null;
      }
      var sample = Protocol.toLengthPrefixed(Protocol.splitAnnexB(message.payload));
      if (sample.length === 0) {
        return null;
      }
      var timing = nextTiming(message.ptsMicros);
      sequence += 1;
      return {
        kind: 'fragment',
        isKey: isKey,
        seconds: timing.decodeTicks / TIMESCALE,
        data: createFragment(sequence, timing.decodeTicks, timing.durationTicks, isKey, sample)
      };
    }

    return {
      handle: function (message) {
        return message.type === Protocol.TYPE_CONFIG ? handleConfig(message) : handleFrame(message);
      },
      setSpeed: function (value) {
        speed = value > 0 ? value : 1;
      }
    };
  }

  return {
    TIMESCALE: TIMESCALE,
    createInitSegment: createInitSegment,
    createFragment: createFragment,
    codecString: codecString,
    createMuxer: createMuxer
  };
});
