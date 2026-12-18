// node render.js <assetsDir> <name> <out.png> [anim] [time] [yaw] [pitch] [w] [h]
// or: node render.js <assetsDir> --batch jobs.json  (jobs: [{name,out,anim,time,yaw,pitch,w,h}])
const {chromium} = require('playwright');
const fs = require('fs'), path = require('path'), http = require('http');
const srv = http.createServer((q, r) => {
  const p = path.join(__dirname, decodeURIComponent(q.url.split('?')[0]));
  if (!fs.existsSync(p)) { r.writeHead(404); return r.end(); }
  r.writeHead(200, {'Content-Type': p.endsWith('.js') ? 'text/javascript' : 'text/html'}); r.end(fs.readFileSync(p));
}).listen(0);
(async () => {
  const A = process.argv[2];
  let jobs;
  if (process.argv[3] === '--batch') jobs = JSON.parse(fs.readFileSync(process.argv[4]));
  else { const [, , , name, out, anim, time, yaw, pitch, w, h] = process.argv; jobs = [{name, out, anim, time: +time || 0, yaw: yaw ? +yaw : 30, pitch: pitch ? +pitch : 12, w: +w || 700, h: +h || 700}]; }
  const b = await chromium.launch({args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader']});
  const pg = await b.newPage({viewport: {width: 1400, height: 1400}});
  for (const j of jobs) {
    await pg.goto(`http://localhost:${srv.address().port}/view.html`);
    await pg.waitForFunction(() => window.ready);
    const geo = JSON.parse(fs.readFileSync(path.join(A, 'geo/entity', j.name + '.geo.json')));
    const ap = path.join(A, 'animations/entity', j.name + '.animation.json');
    const anims = fs.existsSync(ap) ? JSON.parse(fs.readFileSync(ap)) : null;
    const tex = 'data:image/png;base64,' + fs.readFileSync(path.join(A, 'textures/entity', (j.texture || j.name) + '.png')).toString('base64');
    const mp = path.join(A, 'textures/entity', (j.texture || j.name) + '_glowmask.png');
    const mask = fs.existsSync(mp) ? 'data:image/png;base64,' + fs.readFileSync(mp).toString('base64') : null;
    const url = await pg.evaluate(o => window.renderModel(o), {geo, tex, anims, anim: j.anim, time: j.time || 0, yaw: j.yaw ?? 30, pitch: j.pitch ?? 12, w: j.w || 700, h: j.h || 700, bg: j.bg, ground: j.ground, glow: j.glow, mask, night: j.night});
    fs.writeFileSync(j.out, Buffer.from(url.split(',')[1], 'base64'));
  }
  await b.close(); srv.close();
})();
