// Vista previa: npm run vista → http://localhost:4360
// Corre la app de verdad en un emulador de Android con la pantalla de la radio (1280 × 800) y la muestra en el navegador.
// Los botones de afuera mandan los mismos avisos que manda la radio; la app no sabe que existen.
import { createServer } from 'node:http';
import { execFile, spawn } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { readFile } from 'node:fs/promises';
import { homedir } from 'node:os';
import { basename, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const AQUI = fileURLToPath(new URL('.', import.meta.url)), RAIZ = join(AQUI, '..'), PUERTO = Number(process.env.PUERTO ?? 4360), EMU = (process.env.EMU ??= '5582');
const SDK = process.env.ANDROID_SDK_ROOT ?? '/opt/homebrew/share/android-commandlinetools', ADB = join(SDK, 'platform-tools/adb'), AVD = join(homedir(), '.android/avd');
const APP = 'pe.radio.orbita360', DIR = `/sdcard/Android/data/${APP}/files`, APK = join(RAIZ, 'app/build/Orbita360Vista.apk'), TMP = join(AQUI, 'datos');
const { dedo, imagen } = await import('./emulador.mjs');

// Las fotos y la calibración no están en este repositorio (son de la casa del dueño): vista/local.json dice dónde
const local = existsSync(join(AQUI, 'local.json')) ? JSON.parse(readFileSync(join(AQUI, 'local.json'), 'utf8')) : {};
const CAL = local.calibrador ? join(RAIZ, local.calibrador) : null;
const exports_ = () => (local.exports ?? []).flatMap(d => { const p = join(CAL, d); if (!existsSync(p)) return []; return existsSync(join(p, '360CarCalibconfig')) ? [d] : readdirSync(p).map(x => `${d}/${x}`).filter(x => existsSync(join(CAL, x, '360CarCalibconfig'))); });
const tablas = () => { const d = join(CAL ?? '', 'firmware/aw3603D/param'); return CAL && existsSync(d) ? readdirSync(d).filter(x => x.endsWith('.brp') && !x.includes('1080')).map(x => x.slice(0, -4)).sort() : []; };

const correr = (f, a, o = {}) => new Promise((si, no) => execFile(f, a, { maxBuffer: 2e7, timeout: 120000, ...o }, (e, d, err) => (e ? no(new Error(String(err || d || e.message).trim())) : si(String(d)))));
const adb = (...a) => correr(ADB, ['-s', `emulator-${EMU}`, ...a]);
const dormir = ms => new Promise(r => setTimeout(r, ms));
let estado = 'Encendiendo el emulador';

// ---------- emulador y app ----------
const vivo = async () => { try { return (await adb('shell', 'getprop', 'sys.boot_completed')).trim() === '1'; } catch { return false; } };
async function encender() {
  if (await vivo()) return;
  const d = join(AVD, 'orbita360.avd');
  if (!existsSync(d)) {
    mkdirSync(d, { recursive: true });
    writeFileSync(join(d, 'config.ini'), ['AvdId=orbita360', 'abi.type=arm64-v8a', 'disk.dataPartition.size=10G', 'hw.accelerometer=yes', 'hw.cpu.arch=arm64', 'hw.cpu.ncore=6', 'hw.initialOrientation=landscape', 'hw.keyboard=yes', 'hw.lcd.density=160', 'hw.lcd.height=800', 'hw.lcd.width=1280',
      'hw.mainKeys=yes', 'hw.ramSize=3G', 'image.sysdir.1=system-images/android-29/google_apis/arm64-v8a/', 'tag.id=google_apis', 'target=android-29', ''].join('\n'));
    writeFileSync(join(AVD, 'orbita360.ini'), `avd.ini.encoding=UTF-8\npath=${d}\npath.rel=avd/orbita360.avd\ntarget=android-29\n`);
  }
  spawn(join(SDK, 'emulator/emulator'), ['-avd', 'orbita360', '-no-window', '-no-audio', '-no-boot-anim', '-no-snapshot', '-gpu', 'host', '-port', EMU, '-grpc', String(Number(EMU) + 3000), '-grpc-use-token'], { detached: true, stdio: 'ignore' }).unref();
  for (let i = 0; i < 90; i++) { await dormir(2000); if (await vivo()) return; }
  throw new Error('el emulador no encendió');
}
async function instalar() {
  if (!existsSync(APK)) { estado = 'Compilando la app'; await correr(join(RAIZ, 'app/build.sh'), [], { env: { ...process.env, VISTA: '1' } }); }
  const marca = `${statSync(APK).mtimeMs}`, puesta = (await adb('shell', 'cat /data/local/tmp/orbita360 2>/dev/null; true')).trim(), esta = (await adb('shell', `pm path ${APP}; true`)).includes('package:');
  if (puesta !== marca || !esta) {
    estado = 'Instalando la app';
    await adb('install', '-r', '-g', APK);
    await adb('shell', `appops set ${APP} SYSTEM_ALERT_WINDOW allow; mkdir -p ${DIR}/vista; echo ${marca} > /data/local/tmp/orbita360; settings put global hide_error_dialogs 1; settings put secure immersive_mode_confirmations confirmed; settings put system screen_off_timeout 2147483647; svc power stayon true; settings put system accelerometer_rotation 0`);
  }
  if (CAL && !(await adb('shell', `ls ${DIR}/vista/camaras.png 2>/dev/null; true`)).trim()) await cargar(local.inicial, '');
}
async function cargar(carpeta, tabla) {
  if (!exports_().includes(carpeta) || (tabla && !tablas().includes(tabla))) throw new Error('No existe esa carpeta o esa tabla');
  mkdirSync(TMP, { recursive: true });
  const j = join(TMP, 'calibracion.json'), f = join(TMP, 'camaras.png');
  await correr(join(CAL, '.venv/bin/python'), [join(CAL, 'auto/orbita.py'), join(CAL, carpeta), j, '--foto', f, ...(tabla ? ['--tabla', tabla] : [])]);
  await adb('push', f, `${DIR}/vista/camaras.png`); await adb('push', j, `${DIR}/calibracion.json`);
  return resumen();
}
const resumen = () => { const f = join(TMP, 'calibracion.json'); if (!existsSync(f)) return null; const { config, lente, ...j } = JSON.parse(readFileSync(f, 'utf8')); return { ...j, lente: { nombre: lente.nombre, radio: lente.radio } }; };
const abrir = () => adb('shell', 'am', 'start', '-n', `${APP}/.Principal`);
(async () => { try { await encender(); await instalar(); await abrir(); estado = ''; } catch (e) { estado = `No se pudo preparar: ${e.message}`; console.error(e); } })();

// ---------- el carro simulado ----------
const cero = { marcha: 'D', izquierda: false, derecha: false, emergencia: false, di: false, dd: false, ti: false, td: false, maletera: false, velocidad: 0, volante: 0, radarDel: 0, radarTra: 0, contacto: true };
const carro = { ...cero };
let sh = null;
const orden = t => { if (!sh || sh.exitCode !== null) { sh = spawn(ADB, ['-s', `emulator-${EMU}`, 'shell'], { stdio: ['pipe', 'ignore', 'ignore'] }); sh.on('error', () => { sh = null; }); sh.stdin.on('error', () => {}); } sh.stdin.write(`${t}\n`); };
const avisar = d => orden(`cmd activity broadcast -a com.percherry.roundadas.LOOK_AROUND_360_CAN_DataEvent ${Object.entries(d).map(([k, v]) => `--es ${k} '${JSON.stringify(v)}'`).join(' ')}`);
const radar = m => (m ? [1.5, 1.2, 1, 1, 1.25, 1.55].map(k => Math.round(m * k) / 100) : Array(6).fill(-1)), uno = b => (b ? 1 : 0);
const PARTES = {
  gear_box: [['marcha'], c => ({ mode: c.marcha })],
  light: [['izquierda', 'derecha'], c => ({ turn_left: c.izquierda ? 'on' : 'off', turn_right: c.derecha ? 'on' : 'off' })],
  double_flash: [['emergencia'], c => ({ double_flash: uno(c.emergencia) })],
  door: [['di', 'dd', 'ti', 'td', 'maletera'], c => ({ front_left: uno(c.di), front_right: uno(c.dd), back_left: uno(c.ti), back_right: uno(c.td), luggage: uno(c.maletera), hood: 0 })],
  speed: [['velocidad'], c => ({ current_speed: c.velocidad })],
  steering_wheel: [['volante'], c => ({ angle: c.volante })],
  radar: [['radarDel', 'radarTra'], c => ({ front: radar(c.radarDel), back: radar(c.radarTra) })],
};
function mover(x) {
  const nuevo = Object.fromEntries(Object.entries(x).filter(([k, v]) => typeof v === typeof carro[k] && v !== carro[k] && (k !== 'marcha' || 'PRND'.includes(v) && v.length === 1) && (typeof v !== 'number' || Number.isInteger(v))));
  Object.assign(carro, nuevo);
  const d = Object.fromEntries(Object.entries(PARTES).filter(([, [ks]]) => ks.some(k => k in nuevo)).map(([k, [, f]]) => [k, f(carro)]));
  if (Object.keys(d).length) avisar(d);
  if ('contacto' in nuevo) orden(`cmd activity broadcast -a com.nwd.action.ACTION_MCU_STATE_CHANGE --ei extra_mcu_state ${carro.contacto ? 1 : 0}`);
}

const TIPOS = { html: 'text/html; charset=utf-8' };
const leer = async (q, max) => { let c = ''; for await (const t of q) { c += t; if (c.length > max) throw new Error('demasiado grande'); } return JSON.parse(c); };
createServer(async (q, r) => {
  const json = (d, k = 200) => r.writeHead(k, { 'content-type': 'application/json', 'cache-control': 'no-store' }).end(JSON.stringify(d));
  try {
    const u = new URL(q.url, 'http://x').pathname;
    if (q.method === 'POST' && !/^application\/json/.test(q.headers['content-type'] ?? '')) { r.writeHead(415).end(); return; }   // así otra página no puede mandar órdenes
    if (u === '/') { r.writeHead(200, { 'content-type': TIPOS.html, 'cache-control': 'no-store' }).end(await readFile(join(AQUI, 'index.html'))); return; }
    if (u === '/video') {
      if (estado) { json({ estado }, 503); return; }
      let para = () => {}; const fin = () => { para(); r.end(); };
      para = imagen(d => { if (!r.writableNeedDrain && d.length === 4096000) r.write(d); }, fin);
      r.writeHead(200, { 'content-type': 'application/octet-stream', 'cache-control': 'no-store' }); q.on('close', para); r.on('close', para); return;
    }
    if (u === '/estado') { json({ estado, carro, cero, exports: CAL ? exports_() : [], tablas: tablas(), calibracion: resumen() }); return; }
    if (q.method === 'POST' && u === '/dedo') { const [x, y, a] = (await leer(q, 200)).map(Number); if (!(x >= 0 && x < 1280 && y >= 0 && y < 800)) { r.writeHead(400).end(); return; } await dedo(Math.round(x), Math.round(y), a === 1); r.writeHead(204).end(); return; }
    if (q.method === 'POST' && u === '/carro') { mover(await leer(q, 2000)); json(carro); return; }
    if (q.method === 'POST' && u === '/app') { const { a } = await leer(q, 100); if (a === 'abrir') await abrir(); else if (a === 'otra') await adb('shell', 'am', 'start', '-a', 'android.settings.SETTINGS'); else if (a === 'atras') await adb('shell', 'input', 'keyevent', '4'); r.writeHead(204).end(); return; }
    if (q.method === 'POST' && u === '/calibrar') { const { carpeta, tabla } = await leer(q, 400); try { json(await cargar(String(carpeta), String(tabla ?? ''))); } catch (e) { json({ error: e.message.split('\n').at(-1) }, 400); } return; }
    r.writeHead(404).end('No existe');
  } catch (e) { if (!r.headersSent) json({ error: e.message }, 500); else r.end(); }
}).listen(PUERTO, '127.0.0.1', () => console.log(`Órbita 360 en el navegador: http://localhost:${PUERTO}`));
