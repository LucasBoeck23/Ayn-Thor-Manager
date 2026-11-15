const { spawnSync } = require('child_process');
const fs = require('fs');
const os = require('os');
const path = require('path');
const Protocol = require('../web/protocol.js');

const FRAME_INTERVAL_MICROS = 33333;

function generateAnnexB(frameCount, width, height, profile) {
  const result = spawnSync('ffmpeg', [
    '-hide_banner', '-loglevel', 'error',
    '-f', 'lavfi',
    '-i', 'testsrc2=size=' + width + 'x' + height + ':rate=30',
    '-frames:v', String(frameCount),
    '-c:v', 'libx264',
    '-profile:v', profile || 'baseline',
    '-bf', '0',
    '-level', '4.1',
    '-preset', profile === 'high' ? 'veryfast' : 'ultrafast',
    '-tune', 'zerolatency',
    '-pix_fmt', 'yuv420p',
    '-g', '10',
    '-x264-params', 'aud=1',
    '-bsf:v', 'h264_mp4toannexb',
    '-f', 'h264',
    'pipe:1'
  ], { maxBuffer: 64 * 1024 * 1024 });
  if (result.status !== 0) {
    throw new Error('ffmpeg falhou: ' + result.stderr);
  }
  return new Uint8Array(result.stdout);
}

function nalsOfAnnexB(bytes) {
  return Protocol.splitAnnexB(bytes);
}

function groupAccessUnits(nals) {
  const units = [];
  let current = null;
  nals.forEach(function (nal) {
    if ((nal[0] & 0x1f) === 9) {
      current = [];
      units.push(current);
    }
    if (current) {
      current.push(nal);
    }
  });
  return units;
}

function withStartCodes(nals) {
  const parts = [];
  nals.forEach(function (nal) {
    parts.push(Buffer.from([0, 0, 0, 1]), Buffer.from(nal));
  });
  return new Uint8Array(Buffer.concat(parts));
}

function buildMessages(frameCount, width, height, profile) {
  const units = groupAccessUnits(nalsOfAnnexB(generateAnnexB(frameCount, width, height, profile)));
  const messages = [];
  units.forEach(function (unit, index) {
    const parameters = unit.filter(function (nal) {
      const type = nal[0] & 0x1f;
      return type === 7 || type === 8;
    });
    if (index === 0) {
      messages.push(Protocol.encodeMessage(Protocol.TYPE_CONFIG, 0, withStartCodes(parameters), width, height));
    }
    const picture = unit.filter(function (nal) {
      const type = nal[0] & 0x1f;
      return type === 1 || type === 5;
    });
    const isKey = picture.some(function (nal) {
      return (nal[0] & 0x1f) === 5;
    });
    messages.push(Protocol.encodeMessage(
      isKey ? Protocol.TYPE_KEY : Protocol.TYPE_DELTA,
      index * FRAME_INTERVAL_MICROS,
      withStartCodes(picture)));
  });
  return messages;
}

function temporaryFile(name) {
  return path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'thor-')), name);
}

function probe(file, args) {
  const result = spawnSync('ffprobe', ['-v', 'error'].concat(args, [file]), { encoding: 'utf8' });
  return result.stdout.trim();
}

function decodeErrors(file) {
  const result = spawnSync('ffmpeg', ['-v', 'error', '-i', file, '-f', 'null', '-'], { encoding: 'utf8' });
  return result.stderr
    .split('\n')
    .filter((line) => !line.includes('non monotonically increasing dts to muxer'))
    .join('\n')
    .trim();
}

module.exports = { FRAME_INTERVAL_MICROS, buildMessages, temporaryFile, probe, decodeErrors };
