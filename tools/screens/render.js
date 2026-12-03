// TwinTake faithful UI renderer — Compose HUD replicas -> SVG -> PNG (resvg).
// Layouts transcribed from CameraScreen.kt / TopBar / BottomControls / PhotoControls /
// ZoomControls / ManualDrawer / StylesSheet / ReviewScreen (Iteration 24 UI).
const fs = require('fs');
const path = require('path');
const { Resvg } = require('@resvg/resvg-js');

const OUT = process.argv[2] || path.join(__dirname, 'out');
fs.mkdirSync(OUT, { recursive: true });
const FONTS = ['400Regular','500Medium','600SemiBold','700Bold','800ExtraBold']
  .map(w => path.join(__dirname, 'node_modules/@expo-google-fonts/inter', 'Inter_' + w + '.ttf'));

// ---- palette (Theme.kt) ----
const BLACK='#0A0A0B', ON='#F4F4F2', MUTED='#A3A3A0', RED='#E5484D', AMBER='#F5B84C', GREEN='#7BD88F';

// ---- scene embeds ----
const b64 = f => fs.readFileSync(path.join(__dirname, 'crops', f)).toString('base64');
const IMG = {};
for (const f of ['lake-land','lake-port','hiker-port','lake-zoom','lake-mini','hiker-mini','lake-zoom-mini','lake-vivid','lake-center'])
  IMG[f] = 'data:image/jpeg;base64,' + b64(f + '.jpg');

// ---- svg helpers ----
const esc = s => String(s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;');
const txt = (x,y,s,o={}) => `<text x="${x}" y="${y}" font-family="Inter" font-size="${o.size||28}" font-weight="${o.w||600}" fill="${o.fill||ON}" text-anchor="${o.anchor||'start'}"${o.ls?` letter-spacing="${o.ls}"`:''}${o.op?` opacity="${o.op}"`:''}>${esc(s)}</text>`;
const rect = (x,y,w,h,r,fill,op=1) => `<rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${r}" fill="${fill}" opacity="${op}"/>`;
const circ = (cx,cy,r,fill,op=1) => `<circle cx="${cx}" cy="${cy}" r="${r}" fill="${fill}" opacity="${op}"/>`;
const line = (x1,y1,x2,y2,stroke,w,op=1,cap='round') => `<line x1="${x1}" y1="${y1}" x2="${x2}" y2="${y2}" stroke="${stroke}" stroke-width="${w}" opacity="${op}" stroke-linecap="${cap}"/>`;
const img = (id,x,y,w,h,r=0) => r>0
  ? `<g clip-path="url(#c${id})"><image x="${x}" y="${y}" width="${w}" height="${h}" href="${IMG[id]}" preserveAspectRatio="none"/></g>`
  : `<image x="${x}" y="${y}" width="${w}" height="${h}" href="${IMG[id]}" preserveAspectRatio="none"/>`;
const clipDef = (id,x,y,w,h,r) => `<clipPath id="c${id}"><rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${r}"/></clipPath>`;

// liquid glass: translucent near-black + top highlight + hairline rim (LiquidGlass.kt)
let gid = 0;
const glass = (x,y,w,h,r) => {
  const id = ++gid;
  return `<g>
    <rect x="${x}" y="${y+4}" width="${w}" height="${h}" rx="${r}" fill="#000" opacity="0.30"/>
    <rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${r}" fill="#101014" opacity="0.72"/>
    <rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${r}" fill="url(#gHi)"/>
    <rect x="${x+0.75}" y="${y+0.75}" width="${w-1.5}" height="${h-1.5}" rx="${Math.max(r-0.75,0)}" fill="none" stroke="url(#gRim)" stroke-width="1.5"/>
  </g>`;
};

// ---- Material icon paths (24x24 filled) ----
const ICONS = {
  flash_off:'M3.27 3L2 4.27l5 5V13h3v9l3.58-6.14L17.73 20 19 18.73 3.27 3zM17 10h-4l4-8H7v2.18l8.46 8.46L17 10z',
  article:'M19 3H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm-5 14H7v-2h7v2zm3-4H7v-2h10v2zm0-4H7V7h10v2z',
  timelapse:'M16.24 7.76C15.07 6.59 13.54 6 12 6v6l-4.24 4.24c2.34 2.34 6.14 2.34 8.49 0 2.34-2.34 2.34-6.14-.01-8.48zM12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8z',
  cameraswitch:'M20 4h-3.17L15 2H9L7.17 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zm-5 11.5V13H9v2.5L5.5 12 9 8.5V11h6V8.5l3.5 3.5-3.5 3.5z',
  palette:'M12 2C6.49 2 2 6.49 2 12s4.49 10 10 10c1.38 0 2.5-1.12 2.5-2.5 0-.61-.23-1.2-.64-1.67-.08-.1-.13-.21-.13-.33 0-.28.22-.5.5-.5H16c3.31 0 6-2.69 6-6 0-4.96-4.49-9-10-9zm5.5 11c-.83 0-1.5-.67-1.5-1.5S16.67 10 17.5 10s1.5.67 1.5 1.5-.67 1.5-1.5 1.5zm-3-4C13.67 9 13 8.33 13 7.5S13.67 6 14.5 6s1.5.67 1.5 1.5S15.33 9 14.5 9zM5 11.5C5 10.67 5.67 10 6.5 10S8 10.67 8 11.5 7.33 13 6.5 13 5 12.33 5 11.5zm6-4C11 8.33 10.33 9 9.5 9S8 8.33 8 7.5 8.67 6 9.5 6s1.5.67 1.5 1.5z',
  settings:'M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58c.18-.14.23-.41.12-.61l-1.92-3.32c-.12-.22-.37-.29-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54c-.04-.24-.24-.41-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58c-.18.14-.23.41-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z',
  folder:'M10 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z',
  tune:'M3 17v2h6v-2H3zM3 5v2h10V5H3zm10 16v-2h8v-2h-8v-2h-2v6h2zM7 9v2H3v2h4v2h2V9H7zm14 4v-2H11v2h10zm-6-4h2V7h4V5h-4V3h-2v6z',
  splitscreen:'M18 4v5H6V4h12m0-2H6c-1.1 0-2 .9-2 2v5c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm0 13v5H6v-5h12m0-2H6c-1.1 0-2 .9-2 2v5c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2v-5c0-1.1-.9-2-2-2z',
  pip:'M19 11h-8v6h8v-6zm4 8V4.98C23 3.88 22.1 3 21 3H3c-1.1 0-2 .88-2 1.98V19c0 1.1.9 2 2 2h18c1.1 0 2-.9 2-2zm-2 .02H3V4.97h18v14.05z',
  videolib:'M4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6zm16-4H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-8 12.5v-9l6 4.5-6 4.5z',
  photolib:'M22 16V4c0-1.1-.9-2-2-2H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2zm-11-4l2.03 2.71L16 11l4 5H8l3-4zM2 6v14c0 1.1.9 2 2 2h14v-2H4V6H2z',
  expand:'M21 11V3h-8l3.29 3.29-10 10L3 13v8h8l-3.29-3.29 10-10z',
  timer:'M15 1H9v2h6V1zm-4 13h2V8h-2v6zm8.03-6.61l1.42-1.42c-.43-.51-.9-.99-1.41-1.41l-1.42 1.42C16.07 4.74 14.12 4 12 4c-4.97 0-9 4.03-9 9s4.02 9 9 9 9-4.03 9-9c0-2.12-.74-4.07-1.97-5.61zM12 20c-3.87 0-7-3.13-7-7s3.13-7 7-7 7 3.13 7 7-3.13 7-7 7z',
  grid:'M20 2H4c-1.1 0-2 .9-2 2v16c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zM8 20H4v-4h4v4zm0-6H4v-4h4v4zm0-6H4V4h4v4zm6 12h-4v-4h4v4zm0-6h-4v-4h4v4zm0-6h-4V4h4v4zm6 12h-4v-4h4v4zm0-6h-4v-4h4v4zm0-6h-4V4h4v4z',
  stop:'M6 6h12v12H6z',
  play:'M8 5v14l11-7z',
  pause:'M6 19h4V5H6v14zm8-14v14h4V5h-4z',
  close:'M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z',
  wifi:'M1 9l2 2c4.97-4.97 13.03-4.97 18 0l2-2C16.93 2.93 7.08 2.93 1 9zm8 8l3 3 3-3c-1.65-1.66-4.34-1.66-6 0zm-4-4l2 2c2.76-2.76 7.24-2.76 10 0l2-2C15.14 9.14 8.87 9.14 5 13z',
  signal:'M2 22h20V2z',
  battery:'M15.67 4H14V2h-4v2H8.33C7.6 4 7 4.6 7 5.33v15.33C7 21.4 7.6 22 8.33 22h7.33c.74 0 1.34-.6 1.34-1.33V5.33C17 4.6 16.4 4 15.67 4z',
};
const icon = (name,x,y,size,fill=ON,op=1) =>
  `<g transform="translate(${x},${y}) scale(${size/24})" opacity="${op}"><path d="${ICONS[name]}" fill="${fill}"/></g>`;

// ---- shared HUD components ----
const statusBar = (W,y=0) =>
  txt(36,y+52,'9:41',{size:30,w:700}) +
  icon('signal',W-122,y+26,26,ON) + icon('wifi',W-86,y+26,26,ON) + icon('battery',W-48,y+24,28,ON);

const badge = (x,y,label,accent,suffix) => {
  const w = suffix ? 96 : Math.max(64, label.length*17+30);
  return glass(x,y,w,46,10) +
    txt(x+(suffix?14:w/2), y+32, label, {size:26,w:700,fill:accent?AMBER:ON,anchor:suffix?'start':'middle'}) +
    (suffix ? txt(x+52,y+31,suffix,{size:20,w:500,fill:MUTED}) : '');
};

const topBarVideo = W => badge(24,84,'4K',true) + badge(98,84,'30',false,'fps') +
  ['flash_off','article','timelapse','cameraswitch','palette','settings']
    .map((n,i)=>icon(n, W-64-40-(5-i)*0 - (5-i)*76 + (5-i)*0 + i*0 + (W-64-40) - (W-64-40) + (W-64-40-76*(5-i)) - (W-64-40-76*(5-i)) + (W-64-40-76*(5-i)), 87, 40, n==='flash_off'?MUTED:ON)).join('');
// simpler explicit placement:
const topIcons = (names,W,y=87) => names.map((n,i)=>icon(n, W-24-40-(names.length-1-i)*76, y, 40, n==='flash_off'?MUTED:ON)).join('');

const projectPill = (x,y,text='TT_Campaign') => glass(x,y,244,54,27) +
  txt(x+22,y+36,text,{size:26,w:600}) + icon('folder',x+196,y+13,28,MUTED);

const corners = (x0,y0,x1,y1,arm=48) => {
  const s = `stroke="${ON}" stroke-width="5" opacity="0.85" fill="none" stroke-linecap="round"`;
  return `<path d="M${x0+arm} ${y0} H${x0+10} Q${x0} ${y0} ${x0} ${y0+10} V${y0+arm}" ${s}/>`+
         `<path d="M${x1-arm} ${y0} H${x1-10} Q${x1} ${y0} ${x1} ${y0+10} V${y0+arm}" ${s}/>`+
         `<path d="M${x0+arm} ${y1} H${x0+10} Q${x0} ${y1} ${x0} ${y1-10} V${y1-arm}" ${s}/>`+
         `<path d="M${x1-arm} ${y1} H${x1-10} Q${x1} ${y1} ${x1} ${y1-10} V${y1-arm}" ${s}/>`;
};

const pipMini = (x,y,w,h,scene,label='16:9') => {
  const id = ++gid;
  return `<clipPath id="cmini${id}"><rect x="${x}" y="${y}" width="${w}" height="${h}" rx="22"/></clipPath>`+
    `<g clip-path="url(#cmini${id})"><image x="${x}" y="${y}" width="${w}" height="${h}" href="${IMG[scene]}" preserveAspectRatio="none"/></g>`+
    `<rect x="${x+1}" y="${y+1}" width="${w-2}" height="${h-2}" rx="21" fill="none" stroke="#FFF" stroke-opacity="0.35" stroke-width="2"/>`+
    icon('expand',x+w-40,y+12,26,ON) +
    txt(x+16,y+h-16,label,{size:22,w:700,fill:'#000',op:0.5}) + txt(x+15,y+h-17,label,{size:22,w:700});
};

const zoomPill = (cx,y,label='1.0x') => glass(cx-56,y,112,54,27) + txt(cx,y+37,label,{size:28,w:700,fill:AMBER,anchor:'middle'});

const arcRuler = (cx,y,halfW=250,shift=0) => {
  let s = `<path d="M${cx-halfW} ${y-12} Q${cx} ${y+20} ${cx+halfW} ${y-12}" stroke="none" fill="none"/>`;
  const n = 21;
  for (let i=0;i<n;i++){
    const u = (i-(n-1)/2)/((n-1)/2);           // -1..1
    const x = cx + u*halfW + shift;
    if (x<cx-halfW||x>cx+halfW) continue;
    const t = (x-cx)/halfW;
    const yy = y-12 + (1-t*t)*0 + 32*(1-t*t)*0.5 + 12*(t*t); // concave-up approx
    const yBase = y + 16*(1-t*t) - 12;
    const major = i%4===0;
    s += line(x, yBase-(major?22:12), x, yBase, ON, major?3.5:2.5, major?0.75:0.45);
  }
  s += line(cx,y-34,cx,y+8,RED,5,1) + circ(cx,y-40,6,RED);
  return s;
};

const presetRow = (cx,y,active='1x') => {
  const labels=['0.5x','1x','2x','5x','10x']; const w=86,h=52,gap=12;
  const total=labels.length*w+(labels.length-1)*gap; let x=cx-total/2; let s='';
  for (const l of labels){
    const act = l===active;
    s += rect(x,y,w,h,26, act?AMBER:'#FFFFFF', act?1:0.10) +
         txt(x+w/2,y+35,l,{size:26,w:600,fill:act?'#101014':ON,anchor:'middle'});
    x+=w+gap;
  }
  return s;
};

const videoShutter = (cx,cy,rec=false,r=78) => rec
  ? `<circle cx="${cx}" cy="${cy}" r="${r}" fill="none" stroke="${RED}" stroke-width="9"/>`+
    rect(cx-r*0.42,cy-r*0.42,r*0.84,r*0.84,14,RED)
  : `<circle cx="${cx}" cy="${cy}" r="${r}" fill="none" stroke="${ON}" stroke-width="9"/>`+
    circ(cx,cy,r*0.77,RED);
const photoShutter = (cx,cy,r=78) =>
  `<circle cx="${cx}" cy="${cy}" r="${r}" fill="none" stroke="${ON}" stroke-width="9"/>`+circ(cx,cy,r*0.77,ON);

const lensToggle = (cx,y) => {
  const w=440,h=60; const x=cx-w/2;
  return glass(x,y,w,h,30) +
    rect(x+5,y+5,w/2-8,h-10,25,'#FFFFFF',0.14) +
    txt(x+w*0.25,y+39,'Single Lens',{size:26,w:600,anchor:'middle'}) +
    txt(x+w*0.75,y+39,'Front/Back',{size:26,w:600,fill:MUTED,anchor:'middle'});
};
const modeSelector = (cx,y,sel='Video') => {
  const w=252,h=56; const x=cx-w/2;
  return glass(x,y,w,h,28) +
    rect(sel==='Photo'?x+4:x+w/2+1,y+4,w/2-5,h-8,24,'#FFFFFF',0.14) +
    txt(x+w*0.25,y+37,'Photo',{size:26,w:600,fill:sel==='Photo'?ON:MUTED,anchor:'middle'}) +
    txt(x+w*0.75,y+37,'Video',{size:26,w:600,fill:sel==='Video'?ON:MUTED,anchor:'middle'});
};
const gesture = (W,H) => rect(W/2-140,H-34,280,8,4,ON,0.85);
const storage = (cx,y,label='14m left') => txt(cx,y,label,{size:26,w:600,fill:MUTED,anchor:'middle'});

const recStatus = (x,y) => glass(x,y,300,54,27) + circ(x+28,y+27,9,RED) +
  txt(x+50,y+37,'00:12',{size:28,w:700}) +
  [14,22,30,18,10].map((h,i)=>rect(x+150+i*11,y+27-h/2,6,h,3,GREEN,0.9)).join('') +
  icon('stop',x+252,y+12,30,RED);

const DEFS = `<defs>
  <linearGradient id="gHi" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFF" stop-opacity="0.20"/><stop offset="1" stop-color="#FFF" stop-opacity="0.05"/></linearGradient>
  <linearGradient id="gRim" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFF" stop-opacity="0.28"/><stop offset="1" stop-color="#FFF" stop-opacity="0.08"/></linearGradient>
  <radialGradient id="glowA" cx="0.75" cy="0.1" r="0.9"><stop offset="0" stop-color="${AMBER}" stop-opacity="0.16"/><stop offset="1" stop-color="${AMBER}" stop-opacity="0"/></radialGradient>
  <radialGradient id="glowR" cx="0.1" cy="0.85" r="0.9"><stop offset="0" stop-color="${RED}" stop-opacity="0.12"/><stop offset="1" stop-color="${RED}" stop-opacity="0"/></radialGradient>
  <linearGradient id="padX" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#5AA9E6"/><stop offset="0.5" stop-color="#C9C9C9"/><stop offset="1" stop-color="#F5B84C"/></linearGradient>
  <linearGradient id="padY" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFF" stop-opacity="0.55"/><stop offset="0.5" stop-color="#FFF" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity="0.55"/></linearGradient>
</defs>`;

function render(name, W, H, body, extraDefs='') {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${W}" height="${H}" viewBox="0 0 ${W} ${H}">${DEFS}${extraDefs}${body}</svg>`;
  const r = new Resvg(svg, { font: { fontFiles: FONTS, defaultFontFamily: 'Inter', loadSystemFonts: false }, fitTo: { mode: 'width', value: W } });
  fs.writeFileSync(path.join(OUT, name + '.png'), r.render().asPng());
  console.log('rendered', name);
}

const W=824, H=1830, CX=W/2;

// ================= MAIN (video PiP, portrait) =================
render('main', W, H,
  img('lake-port',0,0,W,H) +
  `<rect width="${W}" height="${H}" fill="url(#gTop)"/>` +
  statusBar(W) + topIcons(['flash_off','article','timelapse','cameraswitch','palette','settings'],W) +
  badge(24,84,'4K',true) + badge(98,84,'30',false,'fps') + badge(210,84,'Horizon',true) +
  projectPill(24,158) +
  corners(24,252,800,1120) +
  pipMini(445,480,345,194,'lake-mini') +
  storage(CX,1156) + zoomPill(CX,1176) + arcRuler(CX,1288) + presetRow(CX,1345) +
  icon('tune',53,1468,44,ON) + videoShutter(CX,1490) +
  icon('splitscreen',629,1468,44,ON) + icon('videolib',727,1468,44,ON) +
  lensToggle(CX,1584) + modeSelector(CX,1668,'Video') + gesture(W,H),
  `<linearGradient id="gTop" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#000" stop-opacity="0.45"/><stop offset="0.18" stop-color="#000" stop-opacity="0"/><stop offset="0.62" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity="0.55"/></linearGradient>`
);

// ================= PHOTO (portrait) =================
render('photo', W, H,
  img('hiker-port',0,0,W,H) +
  `<rect width="${W}" height="${H}" fill="url(#gTop)"/>` +
  statusBar(W) + topIcons(['cameraswitch','palette','settings'],W) +
  badge(24,84,'Max',true) + badge(110,84,'HEIC',false) +
  projectPill(24,158) +
  corners(24,252,800,1120) +
  // rule-of-thirds grid (grid ON)
  line(282,252,282,1120,ON,2,0.30,'butt') + line(541,252,541,1120,ON,2,0.30,'butt') +
  line(24,541,800,541,ON,2,0.30,'butt') + line(24,830,800,830,ON,2,0.30,'butt') +
  pipMini(445,480,345,194,'hiker-mini') +
  zoomPill(CX,1176) + arcRuler(CX,1288) + presetRow(CX,1345) +
  // quick settings glass row
  glass(CX-310,1424,620,64,32) +
  icon('flash_off',CX-292,1438,36,MUTED) + icon('timer',CX-236,1438,36,MUTED) +
  rect(CX-180,1434,228,44,22,'#FFFFFF',0.06) +
  rect(CX-178,1436,72,40,20,'#FFFFFF',0.16) +
  txt(CX-142,1463,'Both',{size:22,w:600,anchor:'middle'}) +
  txt(CX-66,1463,'9:16',{size:22,w:600,fill:MUTED,anchor:'middle'}) +
  txt(CX+10,1463,'16:9',{size:22,w:600,fill:MUTED,anchor:'middle'}) +
  icon('grid',CX+66,1438,36,AMBER) +
  circ(CX+140,1456,26,'#FFFFFF',0.14) + icon('pip',CX+122,1438,36,ON) +
  icon('settings',CX+186,1438,36,MUTED) +
  icon('tune',53,1530,44,ON) + photoShutter(CX,1552) +
  // gallery thumbnail
  `<clipPath id="cthumb"><rect x="701" y="1520" width="64" height="64" rx="14"/></clipPath>` +
  `<g clip-path="url(#cthumb)"><image x="701" y="1520" width="64" height="64" href="${IMG['hiker-mini']}" preserveAspectRatio="xMidYMid slice"/></g>` +
  `<rect x="702" y="1521" width="62" height="62" rx="13" fill="none" stroke="#FFF" stroke-opacity="0.4" stroke-width="2"/>` +
  modeSelector(CX,1668,'Photo') + gesture(W,H),
  `<linearGradient id="gTop" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#000" stop-opacity="0.45"/><stop offset="0.18" stop-color="#000" stop-opacity="0"/><stop offset="0.62" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity="0.55"/></linearGradient>`
);


// ================= RECORDING =================
render('recording', W, H,
  img('lake-port',0,0,W,H) +
  `<rect width="${W}" height="${H}" fill="url(#gTop)"/>` +
  statusBar(W) + topIcons(['flash_off','article','timelapse','cameraswitch','palette','settings'],W) +
  badge(24,84,'4K',true) + badge(98,84,'30',false,'fps') + badge(210,84,'Horizon',true) +
  projectPill(24,158) + recStatus(476,158) +
  corners(24,252,800,1120) +
  pipMini(445,480,345,194,'lake-mini') +
  zoomPill(CX,1176) + arcRuler(CX,1288) + presetRow(CX,1345) +
  icon('pause',53,1468,44,ON) + videoShutter(CX,1490,true) +
  icon('splitscreen',629,1468,44,MUTED,0.4) + icon('videolib',727,1468,44,MUTED,0.4) +
  lensToggle(CX,1584) + modeSelector(CX,1668,'Video') + gesture(W,H),
  `<linearGradient id="gTop" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#000" stop-opacity="0.45"/><stop offset="0.18" stop-color="#000" stop-opacity="0"/><stop offset="0.62" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity="0.55"/></linearGradient>`
);

// ================= MANUAL (ISO dial open) =================
{
  const tabs=['EV','Temp','Tint','ISO','Shutter','Blur','Focus'];
  let tabSvg=''; let tx=64;
  tabs.forEach(t=>{ const act=t==='ISO';
    tabSvg += txt(tx,1042,t,{size:24,w:600,fill:act?AMBER:MUTED});
    if(act) tabSvg += circ(tx+14,1058,4,AMBER);
    tx += t==='Shutter'?118:96;
  });
  let dial=''; const dx0=64,dx1=760,dy=1150;
  for(let i=0;i<=32;i++){ const x=dx0+(dx1-dx0)*i/32; const maj=i%4===0;
    dial += line(x,dy-(maj?20:10),x,dy,ON,maj?3:2,maj?0.7:0.35); }
  const nx=dx0+(dx1-dx0)*0.45;
  dial += line(nx,dy-30,nx,dy+6,AMBER,5) + circ(nx,dy-36,6,AMBER);
  render('manual', W, H,
    img('lake-port',0,0,W,H) +
    `<rect width="${W}" height="${H}" fill="url(#gTop)"/>` +
    statusBar(W) + topIcons(['flash_off','article','timelapse','cameraswitch','palette','settings'],W) +
    badge(24,84,'4K',true) + badge(98,84,'30',false,'fps') +
    projectPill(24,158) +
    corners(24,252,800,950) +
    pipMini(445,430,345,194,'lake-mini') +
    glass(24,980,776,224,24) + tabSvg +
    txt(64,1102,'ISO',{size:24,w:600,fill:MUTED}) + txt(760,1102,'800',{size:34,w:700,fill:AMBER,anchor:'end'}) +
    txt(64,1188,'auto',{size:20,w:500,fill:MUTED}) + dial +
    storage(CX,1246) + zoomPill(CX,1264) + arcRuler(CX,1364) + presetRow(CX,1416) +
    icon('tune',53,1524,44,AMBER) + videoShutter(CX,1546,false,72) +
    icon('splitscreen',629,1524,44,ON) + icon('videolib',727,1524,44,ON) +
    lensToggle(CX,1630) + modeSelector(CX,1706,'Video') + gesture(W,H),
    `<linearGradient id="gTop" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#000" stop-opacity="0.45"/><stop offset="0.18" stop-color="#000" stop-opacity="0"/><stop offset="0.62" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity="0.55"/></linearGradient>`
  );
}

// ================= STYLES (Vibrant pad) =================
{
  const presets=['Standard','Amber','Glow','Vibrant','Rich','Cool','Rose','Mono'];
  let chips=''; let px=48;
  presets.forEach(p=>{ const act=p==='Vibrant'; const w=p.length*12+28;
    chips += rect(px,1398,w,44,22,act?AMBER:'#FFFFFF',act?1:0.10) +
      txt(px+w/2,1427,p,{size:21,w:600,fill:act?'#101014':ON,anchor:'middle'});
    px+=w+8;
  });
  render('styles', W, H,
    img('lake-vivid',0,0,W,H) +
    `<rect width="${W}" height="${H}" fill="url(#gTop)"/>` +
    statusBar(W) + topIcons(['flash_off','article','timelapse','cameraswitch','palette','settings'],W) +
    badge(24,84,'4K',true) + badge(98,84,'30',false,'fps') +
    projectPill(24,158) +
    corners(24,252,800,1000) +
    pipMini(445,430,345,194,'lake-mini') +
    storage(CX,1046) + zoomPill(CX,1064) +
    glass(24,1140,776,320,24) +
    txt(48,1184,'VIBRANT',{size:24,w:700,ls:3}) + icon('close',740,1160,32,MUTED) +
    // 2D tone pad
    rect(48,1208,240,170,16,'#888') +
    `<g clip-path="url(#cpad)"><rect x="48" y="1208" width="240" height="170" fill="url(#padX)"/><rect x="48" y="1208" width="240" height="170" fill="url(#padY)"/></g>` +
    `<rect x="49" y="1209" width="238" height="168" rx="15" fill="none" stroke="#FFF" stroke-opacity="0.3" stroke-width="2"/>` +
    circ(221,1259,11,AMBER) + `<circle cx="221" cy="1259" r="11" fill="none" stroke="#FFF" stroke-width="3"/>` +
    txt(48,1400,'',{size:1}) +
    // undertone slider
    txt(320,1236,'Undertone',{size:22,w:600,fill:MUTED}) + txt(752,1236,'+0.2',{size:22,w:700,anchor:'end'}) +
    rect(320,1262,432,6,3,'#FFFFFF',0.15) + rect(320,1262,259,6,3,AMBER) + circ(579,1265,13,ON) +
    txt(320,1320,'Tone',{size:20,w:500,fill:MUTED}) + txt(320,1348,'Color',{size:20,w:500,fill:MUTED}) +
    chips +
    icon('tune',53,1524,44,ON) + videoShutter(CX,1546,false,72) +
    icon('splitscreen',629,1524,44,ON) + icon('videolib',727,1524,44,ON) +
    lensToggle(CX,1630) + modeSelector(CX,1706,'Video') + gesture(W,H),
    `<linearGradient id="gTop" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#000" stop-opacity="0.45"/><stop offset="0.18" stop-color="#000" stop-opacity="0"/><stop offset="0.62" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity="0.55"/></linearGradient>
     <clipPath id="cpad"><rect x="48" y="1208" width="240" height="170" rx="16"/></clipPath>`
  );
}

// ================= ZOOM (5x) =================
render('zoom', W, H,
  img('lake-zoom',0,0,W,H) +
  `<rect width="${W}" height="${H}" fill="url(#gTop)"/>` +
  statusBar(W) + topIcons(['flash_off','article','timelapse','cameraswitch','palette','settings'],W) +
  badge(24,84,'4K',true) + badge(98,84,'30',false,'fps') +
  projectPill(24,158) +
  corners(24,252,800,1120) +
  pipMini(445,480,345,194,'lake-zoom-mini') +
  storage(CX,1156) + zoomPill(CX,1176,'5.0x') + arcRuler(CX,1288,250,-60) + presetRow(CX,1345,'5x') +
  icon('tune',53,1468,44,ON) + videoShutter(CX,1490) +
  icon('splitscreen',629,1468,44,ON) + icon('videolib',727,1468,44,ON) +
  lensToggle(CX,1584) + modeSelector(CX,1668,'Video') + gesture(W,H),
  `<linearGradient id="gTop" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#000" stop-opacity="0.45"/><stop offset="0.18" stop-color="#000" stop-opacity="0"/><stop offset="0.62" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity="0.55"/></linearGradient>`
);

// ================= REVIEW =================
{
  const slider=(x0,x1,y,t)=> rect(x0,y-3,x1-x0,6,3,'#FFFFFF',0.15)+rect(x0,y-3,(x1-x0)*t,6,3,AMBER)+circ(x0+(x1-x0)*t,y,13,AMBER);
  render('review', W, H,
    rect(0,0,W,H,0,BLACK) +
    statusBar(W) +
    txt(36,150,'Review take',{size:46,w:800}) + icon('close',744,108,40,ON) +
    txt(36,200,'Portrait and landscape, side by side.',{size:28,w:500,fill:MUTED}) +
    txt(220,300,'Portrait',{size:26,w:600,fill:MUTED,anchor:'middle'}) +
    `<clipPath id="crp"><rect x="40" y="326" width="360" height="640" rx="18"/></clipPath>` +
    `<g clip-path="url(#crp)"><image x="40" y="326" width="360" height="640" href="${IMG['lake-port']}" preserveAspectRatio="none"/></g>` +
    txt(604,300,'Landscape',{size:26,w:600,fill:MUTED,anchor:'middle'}) +
    `<clipPath id="crl"><rect x="424" y="545" width="360" height="202" rx="18"/></clipPath>` +
    `<g clip-path="url(#crl)"><image x="424" y="545" width="360" height="202" href="${IMG['lake-mini']}" preserveAspectRatio="none"/></g>` +
    // scrubber
    circ(76,1120,36,'#FFFFFF',0.14) + icon('play',56,1100,40,ON) +
    txt(134,1130,'00:04',{size:28,w:700}) + slider(240,640,1120,0.33) + txt(662,1130,'00:12',{size:28,w:600,fill:MUTED}) +
    txt(36,1216,'Trim',{size:26,w:600,fill:MUTED}) +
    rect(36,1252,752,6,3,'#FFFFFF',0.15) + rect(110,1252,600,6,3,AMBER) +
    circ(110,1255,15,ON) + circ(710,1255,15,ON) +
    txt(36,1316,'00:01',{size:26,w:600}) + txt(788,1316,'00:11',{size:26,w:600,anchor:'end'}) +
    rect(36,1400,368,72,36,'#FFFFFF',0.0) + `<rect x="37" y="1401" width="366" height="70" rx="35" fill="none" stroke="#FFF" stroke-opacity="0.35" stroke-width="2"/>` +
    txt(220,1446,'Save originals',{size:28,w:600,anchor:'middle'}) +
    rect(420,1400,368,72,36,ON) + txt(604,1446,'Trim & save',{size:28,w:700,fill:'#101014',anchor:'middle'}) +
    gesture(W,H)
  );
}

// ================= ENHANCE (photo, zoom-enhancement selector) =================
render('enhance', W, H,
  img('lake-zoom',0,0,W,H) +
  `<rect width="${W}" height="${H}" fill="url(#gTop)"/>` +
  statusBar(W) + topIcons(['cameraswitch','palette','settings'],W) +
  badge(24,84,'Max',true) + badge(110,84,'JPEG',false) +
  projectPill(24,158) +
  corners(24,252,800,1000) +
  zoomPill(CX,1060,'5.0x') +
  // photo-settings glass drawer with the Enhance zoom selector
  glass(24,1150,776,330,24) +
  txt(48,1194,'PHOTO SETTINGS',{size:24,w:700,ls:3}) + icon('close',740,1170,32,MUTED) +
  txt(48,1246,'Enhance zoom',{size:26,w:600}) +
  rect(48,1268,728,64,32,'#FFFFFF',0.06) +
  rect(535,1272,237,56,28,AMBER,0.92) +
  txt(169,1308,'Off',{size:24,w:600,fill:MUTED,anchor:'middle'}) +
  txt(411,1308,'Auto',{size:24,w:600,fill:MUTED,anchor:'middle'}) +
  txt(653,1308,'Enhanced',{size:24,w:700,fill:'#101014',anchor:'middle'}) +
  txt(48,1372,'Merges a full-sensor burst to recover real detail at high zoom.',{size:22,w:500,fill:MUTED}) +
  txt(48,1404,'Not AI-invented texture. The original is always kept.',{size:22,w:500,fill:MUTED}) +
  txt(48,1448,'Resolution Max  ·  Format JPEG  ·  cancellable',{size:20,w:500,fill:MUTED,op:0.8}) +
  icon('tune',53,1530,44,ON) + photoShutter(CX,1552) +
  modeSelector(CX,1668,'Photo') + gesture(W,H),
  `<linearGradient id="gTop" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#000" stop-opacity="0.45"/><stop offset="0.18" stop-color="#000" stop-opacity="0"/><stop offset="0.62" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity="0.55"/></linearGradient>`
);

// ================= README banner + OG =================
function brandMark(x,y,s){
  return `<g transform="translate(${x},${y}) scale(${s})">
    <rect x="0" y="0" width="54" height="92" rx="13" fill="none" stroke="${AMBER}" stroke-width="6"/>
    <rect x="26" y="30" width="92" height="54" rx="13" fill="none" stroke="${ON}" stroke-width="6"/>
    <circle cx="102" cy="44" r="9" fill="${RED}"/>
  </g>`;
}
function promo(name,W,H){
  const s = W/1280;
  const phoneP = `<g transform="translate(${W-330*s},${40*s})">
    <rect x="-10" y="-10" width="${220*s+20}" height="${440*s+20}" rx="${36*s}" fill="#161618" stroke="#FFF" stroke-opacity="0.18" stroke-width="2"/>
    <clipPath id="cph${name}"><rect x="0" y="0" width="${220*s}" height="${440*s}" rx="${28*s}"/></clipPath>
    <g clip-path="url(#cph${name})"><image x="0" y="0" width="${220*s}" height="${440*s}" href="${IMG['lake-port']}" preserveAspectRatio="none"/></g>
    <circle cx="${110*s}" cy="${400*s}" r="${22*s}" fill="none" stroke="${ON}" stroke-width="${4*s}"/><circle cx="${110*s}" cy="${400*s}" r="${16*s}" fill="${RED}"/>
  </g>`;
  const phoneL = `<g transform="translate(${W-560*s},${H-210*s})">
    <rect x="-8" y="-8" width="${360*s+16}" height="${162*s+16}" rx="${24*s}" fill="#161618" stroke="#FFF" stroke-opacity="0.18" stroke-width="2"/>
    <clipPath id="cpl${name}"><rect x="0" y="0" width="${360*s}" height="${162*s}" rx="${18*s}"/></clipPath>
    <g clip-path="url(#cpl${name})"><image x="0" y="0" width="${360*s}" height="${162*s}" href="${IMG['lake-land']}" preserveAspectRatio="none"/></g>
    <circle cx="${330*s}" cy="${81*s}" r="${16*s}" fill="none" stroke="${ON}" stroke-width="${3*s}"/><circle cx="${330*s}" cy="${81*s}" r="${11*s}" fill="${RED}"/>
  </g>`;
  const chip=(x,y,label)=>{const w=label.length*13*s+36*s;return rect(x,y,w,44*s,22*s,'#FFFFFF',0.07)+`<rect x="${x+1}" y="${y+1}" width="${w-2}" height="${44*s-2}" rx="${21*s}" fill="none" stroke="#FFF" stroke-opacity="0.18" stroke-width="1.5"/>`+txt(x+w/2,y+29*s,label,{size:22*s,w:600,fill:AMBER,anchor:'middle'});};
  let cx0=64*s; const chips=['9:16 + 16:9','4K HEVC','Horizon Lock'].map(c=>{const r=chip(cx0,H-110*s,c);cx0+=c.length*13*s+36*s+14*s;return r;}).join('');
  render(name,W,H,
    rect(0,0,W,H,0,BLACK) + rect(0,0,W,H,0,'url(#glowA)') + rect(0,0,W,H,0,'url(#glowR)') +
    brandMark(64*s,56*s,0.9*s) +
    txt(64*s+130*s,56*s+66*s,'TwinTake',{size:76*s,w:800}) +
    txt(64*s,56*s+150*s,'One take. Two files.',{size:44*s,w:600,fill:MUTED}) +
    txt(64*s,56*s+208*s,'Dual-format · Horizon Lock · zoom enhancement.',{size:26*s,w:500,fill:MUTED,op:0.8}) +
    chips + phoneL + phoneP
  );
}
promo('banner',1280,420);
promo('og',1200,630);
console.log('ALL DONE');
