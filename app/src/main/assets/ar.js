(()=>{
const css=document.createElement('style');css.textContent=`
body.ar{background:transparent !important}body.ar>header,body.ar>#tk,body.ar>#stage,body.ar>#dock{display:none !important}
#ar{display:none;position:fixed;inset:0}body.ar #ar{display:block}
.win{position:absolute;width:300px;background:#04182dcc;border:2px solid #ffb23f;border-radius:10px;box-shadow:0 0 22px #2fd2ff88;touch-action:none}
.win h3{font-size:12px;letter-spacing:3px;color:#7fe6ff;padding:10px;border-bottom:1px solid #1ea7e0;display:flex;justify-content:space-between}
.win div{padding:10px;max-height:220px;overflow:hidden;white-space:pre-wrap;font-size:14px}.win h3 span{padding:0 8px}
#ad{position:absolute;bottom:14px;left:0;right:0;display:flex;justify-content:center;gap:14px}
#ad button{width:70px;height:70px;border-radius:50%;margin:0;padding:0;font-size:11px;background:#04182dcc;border:3px double #2fd2ff}
#cur{position:fixed;width:26px;height:26px;margin:-13px;border-radius:50%;background:#2fd2ffcc;box-shadow:0 0 18px #2fd2ff;pointer-events:none;display:none;z-index:99}#cur.p{background:#ffb23f;transform:scale(.7)}
#wrap{position:relative}#orb{position:relative}#orb::before,#orb::after{content:"";position:absolute;left:50%;top:50%;width:190px;height:190px;margin:-95px;border-radius:50%;border:3px solid transparent;border-top-color:#2fd2ff;border-bottom-color:#2fd2ff;animation:s 6s linear infinite}
#orb::after{width:220px;height:220px;margin:-110px;border:2px dashed #1ea7e066;animation:s 14s linear infinite reverse}
#boot{position:fixed;inset:0;background:#020812;display:grid;place-items:center;z-index:100;transition:opacity .5s}
#boot i{width:150px;height:150px;border-radius:50%;border:4px double #2fd2ff;box-shadow:0 0 50px #2fd2ff;background:radial-gradient(#2fd2ff 8%,transparent 30%);animation:p 1s infinite alternate}
#boot u{position:absolute;height:2px;width:80%;background:linear-gradient(90deg,transparent,#2fd2ff,transparent)}`;
document.head.append(css);
const el=(t,id,txt)=>{const e=document.createElement(t);if(id)e.id=id;if(txt)e.textContent=txt;return e};
const boot=el('div','boot');boot.append(el('i'),el('u'));document.body.append(boot);setTimeout(()=>boot.style.opacity=0,1500);setTimeout(()=>boot.remove(),2100);
const ar=el('div','ar'),ad=el('div','ad'),cur=el('div','cur');ar.append(ad);document.body.append(ar,cur);
const src={Suhbat:()=>[...$('log').children].slice(-4).map(e=>e.textContent).join('\n\n')||'Gapiring…','Ob-havo':()=>$('weather').textContent,Yangilik:()=>[...$('news').querySelectorAll('p')].slice(0,4).map(e=>e.textContent).join('\n'),Tizim:()=>$('stats').innerText};
const wins={};let z=1;
function toggle(n){if(wins[n]){wins[n].remove();delete wins[n];return}
const w=el('section'),h=el('h3',0,n),x=el('span',0,'✕'),b=el('div',0,src[n]());w.className='win';h.append(x);w.append(h,b);const k=Object.keys(wins).length;w.style.left=40+k*130+'px';w.style.top=40+k*60+'px';w.style.zIndex=++z;x.onclick=()=>toggle(n);
w.onpointerdown=e=>{if(e.target==x)return;grab(w,e.clientX,e.clientY);w.setPointerCapture(e.pointerId)};w.onpointermove=e=>move(e.clientX,e.clientY);w.onpointerup=()=>held=null;ar.append(w);wins[n]=w}
let held=null,dx=0,dy=0;
function grab(w,x,y){held=w;dx=x-w.offsetLeft;dy=y-w.offsetTop;w.style.zIndex=++z}
function move(x,y){if(held){held.style.left=x-dx+'px';held.style.top=y-dy+'px'}}
[['Gapirish',()=>A.listen()],...Object.keys(src).map(n=>[n,()=>toggle(n)]),['Chiqish',()=>A.setAr(false)]].forEach(([n,f])=>{const b=el('button',0,n);b.onclick=f;ad.append(b)});
setInterval(()=>{for(const n in wins)wins[n].lastChild.textContent=src[n]()},1000);
const open=el('button',0);open.innerHTML='🖐<small>AR</small>';open.onclick=()=>A.setAr(true);$('dock').append(open);
window.arState=v=>{document.body.classList.toggle('ar',!!v);cur.style.display='none';held=null;if(v&&!wins.Suhbat)toggle('Suhbat')};
let X=0,Y=0,was=false;
window.hand=(x,y,p,w,h)=>{if(!document.body.classList.contains('ar'))return;if(x<0){cur.style.display='none';held=null;was=false;return}
const W=innerWidth,H=innerHeight,s=Math.max(W/w,H/h),tx=W-(x*w*s-(w*s-W)/2),ty=y*h*s-(h*s-H)/2;X+=(tx-X)*.5;Y+=(ty-Y)*.5;
cur.style.display='block';cur.style.left=X+'px';cur.style.top=Y+'px';cur.classList.toggle('p',p);
if(p&&!was){const t=document.elementFromPoint(X,Y);if(t){const b=t.closest('button,.win h3 span,p'),win=t.closest('.win');if(b)b.click();else if(win)grab(win,X,Y)}}
if(p)move(X,Y);else held=null;was=p};
const old=window.gesture;window.gesture=g=>{if(document.body.classList.contains('ar')&&(g=='Pointing_Up'||g=='Victory'))return;old&&old(g)};
})();
