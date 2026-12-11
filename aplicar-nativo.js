// aplicar-nativo.js — migra o TokPin de WebView para UI 100% nativa.
// Rode dentro de ~/kivo-native:  node aplicar-nativo.js
// Faz: (1) cria os ícones vetoriais, (2) copia TokPinScreen.java,
//      (3) edita o MainActivity.java de forma cirúrgica (sem mexer em download/remux).
const fs = require('fs');
const path = require('path');

const root = process.cwd();
const javaDir = path.join(root, 'src/java/com/carlos/tokpin');
const drawDir = path.join(root, 'src/res/drawable');
const mainPath = path.join(javaDir, 'MainActivity.java');
const screenSrc = path.join(__dirname, 'TokPinScreen.java');

function die(msg) { console.error('ERRO: ' + msg); process.exit(1); }

if (!fs.existsSync(mainPath)) die('rode este script dentro de ~/kivo-native (não achei ' + mainPath + ')');
if (!fs.existsSync(screenSrc)) die('TokPinScreen.java precisa estar na mesma pasta que este script');
if (!fs.existsSync(drawDir)) die('não achei ' + drawDir);

// ---------- 1) ícones vetoriais ----------
const S = (d, w) => ({ d, stroke: w || 2 });   // traço
const F = (d) => ({ d, fill: true });          // preenchido

const SPEAKER = 'M4 9 v6 h4 l5 4 V5 L8 9 H4 z';
const icons = {
  ic_play: [F('M8 5.6 v12.8 a1 1 0 0 0 1.5 0.86 l10.4 -6.4 a1 1 0 0 0 0 -1.72 L9.5 4.74 A1 1 0 0 0 8 5.6 z')],
  ic_pause: [F('M7 5 h3.5 v14 H7 z M13.5 5 H17 v14 h-3.5 z')],
  ic_volume: [F(SPEAKER), S('M16.5 8.5 a5 5 0 0 1 0 7'), S('M19 6 a9 9 0 0 1 0 12')],
  ic_mute: [F(SPEAKER), S('M16 9 l5 6 M21 9 l-5 6')],
  ic_download: [S('M12 4 v12', 2.4), S('M6 12 l6 6 6 -6', 2.4), S('M5 21 h14', 2.4)],
  ic_x: [S('M18 6 L6 18 M6 6 l12 12', 2.4)],
  ic_back: [S('M15 5 l-7 7 7 7', 2.4)],
  ic_chevron: [S('M9 5 l7 7 -7 7', 2.2)],
  ic_history: [S('M3 12 a9 9 0 1 0 3 -6.7'), S('M3 4 v5 h5'), S('M12 7 v5 l4 2')],
  ic_paste: [S('M16 4 h2 a2 2 0 0 1 2 2 v14 a2 2 0 0 1 -2 2 H6 a2 2 0 0 1 -2 -2 V6 a2 2 0 0 1 2 -2 h2'), S('M9 2 h6 v4 H9 z')],
  ic_film: [S('M4 3 h16 a1 1 0 0 1 1 1 v16 a1 1 0 0 1 -1 1 H4 a1 1 0 0 1 -1 -1 V4 a1 1 0 0 1 1 -1 z'), S('M7 3 v18 M17 3 v18 M3 12 h18')],
  ic_lock: [S('M5 11 h14 a2 2 0 0 1 2 2 v7 a2 2 0 0 1 -2 2 H5 a2 2 0 0 1 -2 -2 v-7 a2 2 0 0 1 2 -2 z'), S('M7 11 V7 a5 5 0 0 1 10 0 v4')],
  ic_check: [S('M12 2 a10 10 0 1 0 0 20 a10 10 0 1 0 0 -20 z'), S('M9 12 l2 2 l4 -4')],
  ic_bolt: [S('M4 14 a1 1 0 0 1 -0.78 -1.63 l9.9 -10.2 a0.5 0.5 0 0 1 0.86 0.46 l-1.92 6.02 A1 1 0 0 0 13 10 h7 a1 1 0 0 1 0.78 1.63 l-9.9 10.2 a0.5 0.5 0 0 1 -0.86 -0.46 l1.92 -6.02 A1 1 0 0 0 11 14 z')],
};

function vectorXml(paths) {
  const body = paths.map(p => p.fill
    ? '    <path android:pathData="' + p.d + '" android:fillColor="#FFFFFFFF"/>'
    : '    <path android:pathData="' + p.d + '" android:fillColor="#00000000" android:strokeColor="#FFFFFFFF"'
      + ' android:strokeWidth="' + p.stroke + '" android:strokeLineCap="round" android:strokeLineJoin="round"/>'
  ).join('\n');
  return '<?xml version="1.0" encoding="utf-8"?>\n'
    + '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
    + '    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n'
    + body + '\n</vector>\n';
}

for (const name of Object.keys(icons)) {
  fs.writeFileSync(path.join(drawDir, name + '.xml'), vectorXml(icons[name]));
}
console.log('ok: ' + Object.keys(icons).length + ' ícones vetoriais em src/res/drawable');

// ---------- 2) TokPinScreen.java ----------
fs.copyFileSync(screenSrc, path.join(javaDir, 'TokPinScreen.java'));
console.log('ok: TokPinScreen.java copiado');

// ---------- 3) MainActivity.java (edição cirúrgica) ----------
let src = fs.readFileSync(mainPath, 'utf8');

const startMark = 'setContentView(R.layout.activity_main);';
const endMark = 'webView.loadUrl("file:///android_asset/index.html");';
const a = src.indexOf(startMark);
const b = src.indexOf(endMark);
if (a < 0 || b < 0 || b < a) {
  die('o MainActivity já parece ter sido migrado (ou mudou). Nada foi alterado no MainActivity.java.');
}
src = src.slice(0, a)
  + 'screen = new TokPinScreen(this, new AndroidDownloader(this));\n'
  + '        setContentView(screen.root());'
  + src.slice(b + endMark.length);

const fieldMark = 'private WebView webView;';
if (src.indexOf(fieldMark) < 0) die('não achei "' + fieldMark + '" no MainActivity.java');
src = src.replace(fieldMark, fieldMark + '\n    private TokPinScreen screen;');

const recvMark = 'private BroadcastReceiver downloadCompleteReceiver;';
if (src.indexOf(recvMark) < 0) die('não achei "' + recvMark + '" no MainActivity.java');
src = src.replace(recvMark,
  recvMark + '\n\n'
  + '    @Override\n'
  + '    public void onBackPressed() {\n'
  + '        if (screen != null && screen.onBack()) return;\n'
  + '        super.onBackPressed();\n'
  + '    }');

fs.writeFileSync(mainPath, src);
console.log('ok: MainActivity.java editado (WebView removido do onCreate, voltar tratado)');
console.log('\nPronto. Agora compile como sempre. Para desfazer: git checkout -- . && git clean -fd src/res/drawable/ic_*.xml src/java/com/carlos/tokpin/TokPinScreen.java');
