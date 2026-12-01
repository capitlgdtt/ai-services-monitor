const el = id => document.getElementById(id);
const colors = ['#127657','#b45b1a'];
let rows = [], version = 0, quote = null;
const date = day => new Date(Date.now()+day*86400000).toISOString().slice(0,10);
el('from').value=date(-30); el('to').value=date(0);
const options = (select,items,value) => { select.replaceChildren(...items.map(x=>new Option(x,x))); if(items.includes(value)) select.value=value; };
async function get(path,params={}) {
  const r=await fetch('/api/v1/market/'+path+'?'+new URLSearchParams(params));
  if(!r.ok) throw Error('Запрос завершился с кодом '+r.status);
  return r.json();
}
const money = (n,c) => n==null?'—':n.toLocaleString('ru',{maximumFractionDigits:8})+' '+c;
function chart(){
 const canvas=el('graph'), ctx=canvas.getContext('2d'), w=canvas.clientWidth,h=canvas.clientHeight,dpr=devicePixelRatio;
 canvas.width=w*dpr;canvas.height=h*dpr;ctx.scale(dpr,dpr);
 const key=el('direction').value, known=rows.filter(r=>r[key]!=null);
 if(!known.length){ctx.fillText('Нет опубликованной цены',16,40);return;}
 const currencies=[...new Set(known.map(r=>r.currency))];
 if(currencies.length>1){ctx.fillText('В выборке несколько валют. См. таблицу.',16,40);return;}
 const max=Math.max(...known.map(r=>r[key]),0.00000001), dates=rows.map(r=>Date.parse(r.observedAt)),lo=Math.min(...dates),hi=Math.max(...dates);
 ctx.font='12px Segoe UI';ctx.fillStyle='#42584c';
 for(let i=0;i<=4;i++){const y=15+(h-52)*i/4;ctx.strokeStyle='#dde4dd';ctx.beginPath();ctx.moveTo(82,y);ctx.lineTo(w-15,y);ctx.stroke();ctx.fillText(money(max*(1-i/4),currencies[0]),2,y+4);}
 ctx.fillText(new Date(lo).toISOString().slice(0,10),82,h-7);ctx.fillText(new Date(hi).toISOString().slice(0,10),Math.max(85,w-85),h-7);
 const names=[...new Set(rows.map(r=>r.service))].sort();el('legend').replaceChildren();
 names.forEach((name,i)=>{const color=colors[i], label=document.createElement('span');label.textContent=name;label.style.setProperty('--color',color);el('legend').append(label);
 let last=null;for(const r of rows.filter(r=>r.service===name)){if(r[key]==null){last=null;continue;}
 const x=82+(w-100)*(hi===lo?0.5:(Date.parse(r.observedAt)-lo)/(hi-lo)),y=15+(h-52)*(1-r[key]/max);
 ctx.strokeStyle=color;ctx.fillStyle=color;if(last){ctx.beginPath();ctx.moveTo(...last);ctx.lineTo(x,y);ctx.stroke();}ctx.beginPath();ctx.arc(x,y,3,0,2*Math.PI);ctx.fill();last=[x,y];}});
}
function render(){
 const prev=new Map();el('rows').replaceChildren();el('legend').replaceChildren();
 for(const r of rows){const tr=document.createElement('tr'), p=prev.get(r.service), diff=[];
 if(p){if(p.membership!==r.membership)diff.push('Состав');if(p.membership==='present'&&r.membership==='present'){if(p.input!==r.input)diff.push('Вход');if(p.output!==r.output)diff.push('Выход');}}
 const state={absent:'Отсутствует',unknown:'Охват неизвестен'};
 for(const val of [r.observedAt.replace('T',' ').slice(0,19),r.service,r.model,money(r.input,r.currency),money(r.output,r.currency),diff.join(', ')||state[r.membership]||'—'])tr.insertCell().textContent=val;
 const cell=tr.insertCell();if(/^https?:\/\//.test(r.source)){const a=document.createElement('a');a.href=r.source;a.textContent=new URL(r.source).hostname;cell.append(a);}else cell.textContent=r.source;
 prev.set(r.service,r);el('rows').append(tr);}
 el('json').disabled=el('csv').disabled=!rows.length;chart();
}
function download(kind){
 const cols=['taskId','observedAt','service','source','model','membership','currency','input','output',...(quote?['fxDate','rubPerUsd','fxSource']:[])];
 const cell=v=>{let s=String(v??'');if(/^[=+@\-\t\r]/.test(s))s="'"+s;return '"'+s.replaceAll('"','""')+'"';};
 const data=kind==='json'?JSON.stringify(rows,null,2):[cols.join(','),...rows.map(r=>cols.map(k=>cell(r[k])).join(','))].join('\r\n');
 const url=URL.createObjectURL(new Blob([data],{type:kind==='json'?'application/json':'text/csv;charset=utf-8'}));const a=document.createElement('a');a.href=url;a.download='observations.'+kind;a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
}
async function refresh(reload){
 const v=++version,q=Object.fromEntries(['left','right','from','to'].map(k=>[k,el(k).value]));
 rows=[];quote=null;el('insight').textContent='';render();el('fees').replaceChildren();el('status').textContent='Загрузка…';
 try{if(!q.left||!q.right){el('status').textContent='В базе пока нет наблюдений.';return;}
 if(reload){const models=await get('models',q);if(v!==version)return;options(el('model'),models,el('model').value);}
 const model=el('model').value;
 const currency=el('currency').value;
 const [data,fees]=await Promise.all([model?get(currency?'valued-series':'series',{...q,model,currency}):[],get('tariffs',q)]);
 if(v!==version)return;quote=data.quote??null;rows=quote?data.rows.map(r=>({...r,fxDate:quote.effectiveDate,rubPerUsd:quote.rubPerUsd,fxSource:quote.source})):data;render();el('status').textContent=rows.length?'Наблюдений за период: '+rows.length:'Нет наблюдений модели за период.';
 if(quote)el('status').textContent+=' · Курс ЦБ на '+quote.effectiveDate+': '+quote.rubPerUsd+' RUB/USD';
 for(const f of fees){const line=document.createElement('div');line.textContent=[f.service,f.item,money(f.amount,f.currency),f.unit,f.observedAt].join(' · ');el('fees').append(line);}if(!fees.length)el('fees').textContent='Нет тарифов за выбранный период.';
 }catch(e){if(v===version)el('status').textContent=e.message;}
}
el('filters').onsubmit=e=>e.preventDefault();for(const k of ['left','right','from','to','model','currency'])el(k).onchange=()=>refresh(k!=='model');
el('direction').onchange=chart;window.addEventListener('resize',chart);for(const k of ['csv','json'])el(k).onclick=()=>download(k);
try{const services=await get('services');options(el('left'),services,'openrouter');options(el('right'),services,'deepinfra');await refresh(true);}catch(e){el('status').textContent=e.message;}

async function insight(action) {
 const v=version, points=rows.filter(r=>r.service===el('left').value);
 const message=el('insight');
 if(points.length<(action==='summary'?2:1)){message.textContent='Недостаточно снимков первого сервиса за период.';return;}
 const first=points[0], last=points.at(-1);
 const params=action==='summary'?{service:first.service,from:first.taskId,to:last.taskId}:{snapshot:last.taskId};
 message.textContent='Обработка…';
 try {
 const res=await fetch('/api/v1/insights/'+(action==='summary'?'summary':'classification')+'?'+new URLSearchParams(params),{method:'POST'});
 if(!res.ok) throw Error(res.status===422?'В этом снимке нет описаний моделей.':'Сводка недоступна · HTTP '+res.status);
 const answer=await res.json();
 if(version===v)message.textContent=answer.summary??('Категория по выборке описаний: '+answer.sampleCategory);
 }catch(e){if(version===v)message.textContent=e.message;}
}
el('classify').onclick=()=>insight('classify');el('summary').onclick=()=>insight('summary');
