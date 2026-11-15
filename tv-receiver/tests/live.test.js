const test = require('node:test');
const assert = require('node:assert');
const Live = require('../web/live.js');

test('buffer no alvo ou abaixo toca em velocidade normal', () => {
  assert.strictEqual(Live.catchUpSpeedFor(0.05, 0.05, Live.RATE_GENTLE), Live.RATE_NORMAL);
  assert.strictEqual(Live.catchUpSpeedFor(0.01, 0.05, Live.RATE_FAST), Live.RATE_NORMAL);
});

test('o excesso sobre o alvo acelera em degraus de 20, 80 e 200 ms', () => {
  assert.strictEqual(Live.catchUpSpeedFor(0.08, 0.05, Live.RATE_NORMAL), Live.RATE_GENTLE);
  assert.strictEqual(Live.catchUpSpeedFor(0.2, 0.05, Live.RATE_NORMAL), Live.RATE_FAST);
  assert.strictEqual(Live.catchUpSpeedFor(0.3, 0.05, Live.RATE_NORMAL), Live.RATE_FASTEST);
});

test('um excesso pequeno mantem a velocidade atual para nao oscilar', () => {
  assert.strictEqual(Live.catchUpSpeedFor(0.06, 0.05, Live.RATE_GENTLE), Live.RATE_GENTLE);
  assert.strictEqual(Live.catchUpSpeedFor(0.06, 0.05, Live.RATE_NORMAL), Live.RATE_NORMAL);
});

test('o alvo de buffer sobe a cada travada curta e desce devagar depois de 5 s sem travar', () => {
  const target = Live.createLatencyTarget();

  assert.strictEqual(target.current(0), 0.05);
  target.onStall(1000);
  assert.ok(Math.abs(target.current(1000) - 0.07) < 1e-9);
  assert.ok(Math.abs(target.current(5999) - 0.07) < 1e-9);
  assert.ok(Math.abs(target.current(6000) - 0.06) < 1e-9);
});

test('o alvo de buffer tem piso de 30 ms e teto de 150 ms', () => {
  const target = Live.createLatencyTarget();

  for (let stall = 0; stall < 20; stall++) {
    target.onStall(stall);
  }
  assert.ok(Math.abs(target.current(20) - 0.15) < 1e-9);

  let now = 20;
  for (let step = 0; step < 40; step++) {
    now += 5000;
    target.current(now);
  }
  assert.ok(Math.abs(target.current(now) - 0.03) < 1e-9);
});

test('so travadas curtas durante o jogo sobem o alvo', () => {
  assert.strictEqual(Live.isJitterStall(120, 5000, true), true);
  assert.strictEqual(Live.isJitterStall(120, 5000, false), false);
  assert.strictEqual(Live.isJitterStall(1200, 5000, true), false);
  assert.strictEqual(Live.isJitterStall(120, 400, true), false);
});

test('so pula quando o atraso passa de 1 s e sempre para um quadro chave a frente', () => {
  const keys = [1, 3, 5];

  assert.strictEqual(Live.seekTarget(0.9, 2, 5.5, keys), null);
  assert.strictEqual(Live.seekTarget(1.2, 2, 5.5, keys), 5);
  assert.strictEqual(Live.seekTarget(1.2, 2, 4.5, keys), 3);
});

test('sem quadro chave a frente nao pula', () => {
  assert.strictEqual(Live.seekTarget(0.9, 5.2, 6, [1, 3, 5]), null);
});

test('a limpeza do buffer para num quadro chave para nao apagar o que ainda vai tocar', () => {
  const keys = [0, 4, 8];

  assert.strictEqual(Live.trimEnd(keys, 9.5, 0), 8);
  assert.strictEqual(Live.trimEnd(keys, 8.5, 0), 4);
});

test('a limpeza espera acumular pelo menos um segundo atras', () => {
  assert.strictEqual(Live.trimEnd([0, 4], 4.5, 0), null);
  assert.strictEqual(Live.trimEnd([4], 6, 3.5), null);
  assert.strictEqual(Live.trimEnd([4], 6, 2.9), 4);
});

test('quadros chave apagados saem da lista', () => {
  assert.deepStrictEqual(Live.keysFrom([0, 4, 8], 4), [4, 8]);
});

test('fila curta nao perde nada', () => {
  const frames = [{ isKey: true }, { isKey: false }];

  assert.deepStrictEqual(Live.dropStaleFrames(frames, 10), { kept: frames, dropped: 0 });
});

test('fila longa descarta ate o ultimo quadro chave', () => {
  const frames = [{ isKey: true }, { isKey: false }, { isKey: false }, { isKey: true }, { isKey: false }];

  const result = Live.dropStaleFrames(frames, 3);

  assert.strictEqual(result.dropped, 3);
  assert.deepStrictEqual(result.kept, frames.slice(3));
});

test('fila longa sem quadro chave novo e mantida para nao quebrar a decodificacao', () => {
  const frames = [{ isKey: true }, { isKey: false }, { isKey: false }, { isKey: false }];

  assert.deepStrictEqual(Live.dropStaleFrames(frames, 2), { kept: frames, dropped: 0 });
});

test('concatena os fragmentos pendentes num unico append', () => {
  const joined = Live.concatBytes([new Uint8Array([1, 2]), new Uint8Array([3])]);

  assert.deepStrictEqual(Array.from(joined), [1, 2, 3]);
});

test('identifica o navegador da Samsung TV pelo user agent', () => {
  const tizen = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 6.0) AppleWebKit/537.36 (KHTML, like Gecko) 76.0.3809.146/6.0 TV Safari/537.36';
  const browser = 'Mozilla/5.0 (SMART-TV; Linux; Tizen 7.0) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/5.0 Chrome/94.0.4606.31 TV Safari/537.36';

  assert.strictEqual(Live.describeBrowser(tizen), 'Tizen 6.0');
  assert.strictEqual(Live.describeBrowser(browser), 'Tizen 7.0 SamsungBrowser 5.0 Chrome 94');
  assert.strictEqual(Live.describeBrowser('curl/8'), 'navegador desconhecido');
});

test('o relatorio tem uma linha de resumo seguida do JSON completo', () => {
  const stats = {
    lag: 0.123, target: 0.05, rate: 1.05, playback: 0.974, bytesPerSecond: 500000, stalls: 2, seeks: 1, tvDrops: 0, decoderDropped: 3,
    arrival: { average: 41.4, max: 95.6 }, roundTrip: 7
  };
  const environment = { userAgent: 'Tizen 6.5', webrtc: true, webcodecs: false };

  const report = Live.buildReport(stats, environment);
  const lines = report.split('\n');

  assert.strictEqual(lines[0], 'chegada 41/96 ms | buffer 123/50 ms | ritmo 1.05x | reproducao 0.97x | 4000 kbps | travadas 2 | saltos 1 | buracos 0 (trechos 0) | descartes 0 | perdidos 3 | Tizen 6.5 | WebRTC sim | WebCodecs nao');
  assert.deepStrictEqual(JSON.parse(lines.slice(1).join('\n')), { stats, environment });
});

test('o comando do Thor liga e desliga os dados na tela', () => {
  assert.deepStrictEqual(Live.parseControl('{"showStats":true}'), { showStats: true });
  assert.deepStrictEqual(Live.parseControl('{"showStats":false}'), { showStats: false });
});

test('comandos invalidos sao ignorados', () => {
  assert.strictEqual(Live.parseControl('nao e json'), null);
  assert.strictEqual(Live.parseControl('null'), null);
  assert.deepStrictEqual(Live.parseControl('{"showStats":"sim"}'), {});
});

test('sem resposta de sincronia a chegada aparece como desconhecida', () => {
  assert.strictEqual(Live.describeArrival({ arrival: null }), 'chegada ?');
});

test('a resposta de sincronia do Thor e reconhecida', () => {
  assert.deepStrictEqual(Live.parseControl('{"sync":12.5,"thorMicros":900000}'), { sync: 12.5, thorMicros: 900000 });
});

test('a sincronia converte o relogio da TV no relogio do Thor usando metade da ida e volta', () => {
  const sync = Live.createClockSync();

  sync.accept(1000, 5_010_000, 1020);

  assert.strictEqual(sync.roundTripMs(), 20);
  assert.strictEqual(sync.thorNowMs(1020), 5020);
});

test('a sincronia usa a amostra com menor ida e volta', () => {
  const sync = Live.createClockSync();

  sync.accept(1000, 5_100_000, 1200);
  sync.accept(2000, 6_005_000, 2010);

  assert.strictEqual(sync.roundTripMs(), 10);
  assert.strictEqual(sync.thorNowMs(2010), 6010);
});

test('sem sincronia nao ha relogio do Thor', () => {
  assert.strictEqual(Live.createClockSync().thorNowMs(100), null);
});

test('o pedido de sincronia leva o horario da TV', () => {
  assert.deepStrictEqual(JSON.parse(Live.createClockSync().request(123.4567)), { sync: 123.457 });
});

test('a janela de latencia guarda media e maximo das ultimas amostras', () => {
  const window = Live.createLatencyWindow();

  assert.strictEqual(window.summary(), null);
  [10, 20, 60].forEach((value) => window.record(value));

  assert.deepStrictEqual(window.summary(), { average: 30, max: 60 });
});

test('a velocidade real de reproducao compara o tempo do video com o relogio', () => {
  const meter = Live.createPlaybackMeter();

  assert.strictEqual(meter.speed(), null);
  meter.record(0, 10);
  meter.record(1000, 10.8);

  assert.ok(Math.abs(meter.speed() - 0.8) < 1e-9);
});

test('a velocidade de reproducao usa so os ultimos 2 s', () => {
  const meter = Live.createPlaybackMeter();

  meter.record(0, 0);
  meter.record(1000, 0.2);
  meter.record(2500, 1.7);
  meter.record(3000, 2.2);

  assert.ok(Math.abs(meter.speed() - 1) < 1e-9);
  meter.reset();
  assert.strictEqual(meter.speed(), null);
});

test('a versao da pagina enviada pelo Thor e reconhecida', () => {
  assert.deepStrictEqual(Live.parseControl('{"pageVersion":"1731600000"}'), { pageVersion: '1731600000' });
  assert.deepStrictEqual(Live.parseControl('{"pageVersion":""}'), {});
});

test('dentro de um trecho do buffer nao ha buraco para pular', () => {
  assert.strictEqual(Live.gapJumpTarget([[0, 5]], 2), null);
  assert.strictEqual(Live.gapJumpTarget([[0, 2], [2.1, 5]], 1.5), null);
});

test('parado num buraco pequeno, pula para o inicio do proximo trecho', () => {
  assert.strictEqual(Live.gapJumpTarget([[0, 2], [2.1, 5]], 2), 2.101);
  assert.strictEqual(Live.gapJumpTarget([[3, 5]], 1.5), 3.001);
});

test('buraco grande demais nao e pulado', () => {
  assert.strictEqual(Live.gapJumpTarget([[0, 2], [6, 9]], 2), null);
});
