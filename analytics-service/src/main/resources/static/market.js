import {DEFAULT_GAP_MS, MAX_LINES, MAX_SERVICES, filterModels, latestByService, priceSeries, sortComparison} from './comparison.js';

import {renderRegionalAccess} from './regional-access.js';
import {groupModels} from './model-catalogue.js';

const el = id => document.getElementById(id);
const colors = ['#127657', '#ab521c', '#3763a4', '#994d86', '#795d06', '#4d6170'];
let rows = [], version = 0, quote = null;
let availableServices = [];
let catalogue = new Map();
let catalogueRequest;
let selectedServices = [];
let graphServices = new Set();
let sortField = 'service';
let ascending = true;
let maxGapMs = DEFAULT_GAP_MS;
const date = day => new Date(Date.now()+day*86400000).toISOString().slice(0,10);
el('from').value=date(-30); el('to').value=date(0);
function options(select, items, value, placeholder) {
    const firstOption = new Option(placeholder, '');
    firstOption.disabled = true;
    select.replaceChildren(firstOption, ...items.map(item => new Option(item, item)));
    select.value = items.includes(value) ? value : '';
}

function modelOptions() {
    const search = el('model-search').value.trim().toLowerCase().replace(/\bclaude-falbe\b/g, 'claude-fable');
    const service = el('catalogue-service').value;
    const models = [...catalogue.keys()].filter(model => !service || catalogue.get(model).has(service)).sort();
    const matches = filterModels(models, search);
    const exact = matches.find(model => model === search)
        ?? matches.find(model => model.slice(model.indexOf('/') + 1) === search);
    const selected = search && matches.length === 1 ? matches[0] : exact ?? el('model').value;
    options(el('model'), matches, selected, matches.length ? 'Выберите модель' : 'Модели не найдены');
    el('model-search-status').textContent = search
        ? selected && matches.includes(selected) ? `Выбрана модель ${selected}`
            : matches.length ? `Найдено моделей: ${matches.length}. Выберите модель в списке.`
                : 'За выбранный период совпадений нет.'
        : service ? `Моделей в каталоге сервиса за период: ${models.length}` : '';
    renderModelAvailability();
}

function renderModelAvailability() {
    const model = el('model').value;
    const entries = [...(catalogue.get(model) ?? [])].sort(([a], [b]) => a.localeCompare(b));
    el('model-availability').hidden = !entries.length;
    const list = el('model-services');
    list.replaceChildren();
    el('model-service-count').textContent = 'Модель встречалась за выбранный период у ' + entries.length + ' сервисов';
    for (const [service, original] of entries) {
        const item = document.createElement('li');
        const button = document.createElement('button');
        button.type = 'button';
        button.dataset.service = service;
        const picked = selectedServices.includes(service);
        button.textContent = service + (original === model ? '' : ' · ' + original) + (picked ? ' · добавлен' : ' +');
        button.disabled = picked || selectedServices.length >= MAX_SERVICES;
        button.onclick = () => addServices([service], true);
        item.append(button);
        list.append(item);
    }
    el('add-matching-services').disabled = entries.every(([service]) => selectedServices.includes(service))
        || selectedServices.length >= MAX_SERVICES;
}

function modelsForPeriod(from, to) {
    const key = from + '/' + to;
    if (catalogueRequest?.key !== key || catalogueRequest.expires <= Date.now()) {
        const request = {key, expires: Date.now() + 60_000, promise: get('catalogue', {from, to})};
        catalogueRequest = request;
        request.promise.catch(() => { if (catalogueRequest === request) catalogueRequest = undefined; });
    }
    return catalogueRequest.promise;
}
async function get(path,params={}) {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    for (const item of Array.isArray(value) ? value : [value]) search.append(key, item);
  }
  const r=await fetch('/api/v1/market/'+path+'?'+search);
  if(!r.ok) throw Error('Запрос завершился с кодом '+r.status);
  return r.json();
}
const money = (n,c) => n==null?'—':n.toLocaleString('ru',{maximumFractionDigits:8})+' '+c;
const axisTime = new Intl.DateTimeFormat('ru', {
    timeZone: 'UTC', day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit',
});

function chart() {
    const canvas = el('graph'), ctx = canvas.getContext('2d');
    const width = canvas.clientWidth, height = canvas.clientHeight, dpr = devicePixelRatio;
    canvas.width = width * dpr;
    canvas.height = height * dpr;
    ctx.scale(dpr, dpr);
    ctx.font = '12px Segoe UI';
    ctx.fillStyle = '#42584c';

    const legend = el('legend'), note = el('graph-note');
    legend.replaceChildren();
    note.textContent = '';
    if (!graphServices.size) {
        ctx.fillText('Выберите сервисы для графика.', 16, 40);
        return;
    }
    const direction = el('direction').value;
    const series = [...graphServices].map((service, index) => ({
        service, color: colors[index],
        ...priceSeries(rows.filter(row => row.service === service), direction, maxGapMs),
    })).filter(entry => entry.segments.length);
    const points = series.flatMap(entry => entry.segments.flat());
    if (!points.length) {
        ctx.fillText('Нет опубликованной цены', 16, 40);
        return;
    }
    const currencies = new Set(points.map(point => point.currency));
    if (currencies.size > 1) {
        ctx.fillText('Выберите общую валюту для графика.', 16, 40);
        note.textContent = 'Исходные ставки доступны в таблице.';
        return;
    }
    const gapMinutes = maxGapMs / 60_000;
    note.textContent = `Точки — наблюдения по UTC. Пунктир отмечает паузу в сборе свыше ${Math.floor(gapMinutes / 60)} ч ${gapMinutes % 60} мин. При неизвестной цене линия обрывается.`;

    const [currency] = currencies;
    let low = Infinity, high = -Infinity, maxPrice = 0.00000001;
    for (const point of points) {
        low = Math.min(low, point.time);
        high = Math.max(high, point.time);
        maxPrice = Math.max(maxPrice, point.price);
    }
    const left = Math.min(115, width / 3), right = width - 18;
    const top = 14, bottom = height - 34;
    const x = time => left + (right - left) * (high === low ? 0.5 : (time - low) / (high - low));
    const y = price => bottom - (bottom - top) * price / maxPrice;
    ctx.strokeStyle = '#dde4dd';
    for (let tick = 0; tick <= 4; tick++) {
        const price = maxPrice * tick / 4;
        const lineY = y(price);
        ctx.beginPath();
        ctx.moveTo(left, lineY);
        ctx.lineTo(right, lineY);
        ctx.stroke();
        ctx.fillText(money(price, currency), 2, lineY + 4, left - 6);
    }
    ctx.textAlign = 'center';
    if (low === high) {
        ctx.fillText(axisTime.format(low) + ' UTC', x(low), height - 9);
    } else {
        const ticks = width < 500 ? 2 : 4;
        for (let tick = 0; tick < ticks; tick++) {
            const time = low + (high - low) * tick / (ticks - 1);
            ctx.textAlign = tick === 0 ? 'left' : tick === ticks - 1 ? 'right' : 'center';
            ctx.fillText(axisTime.format(time), x(time), height - 9);
        }
    }

    for (const {service, color, segments, gaps} of series) {
        const label = document.createElement('span');
        label.textContent = service;
        label.style.setProperty('--color', color);
        legend.append(label);
        ctx.strokeStyle = ctx.fillStyle = color;
        ctx.save();
        ctx.setLineDash([5, 5]);
        ctx.globalAlpha = 0.6;
        ctx.lineWidth = 1.5;
        for (const [from, to] of gaps) {
            ctx.beginPath();
            ctx.moveTo(x(from.time), y(from.price));
            ctx.lineTo(x(to.time), y(to.price));
            ctx.stroke();
        }
        ctx.restore();
        ctx.lineWidth = 2;
        for (const segment of segments) {
            if (segment.length > 1) {
                ctx.beginPath();
                ctx.moveTo(x(segment[0].time), y(segment[0].price));
                for (const point of segment.slice(1)) ctx.lineTo(x(point.time), y(point.price));
                ctx.stroke();
            }
            for (const point of segment) {
                ctx.beginPath();
                ctx.arc(x(point.time), y(point.price), 3, 0, 2 * Math.PI);
                ctx.fill();
            }
        }
    }
}

function sourceCell(row, url) {
    const cell = row.insertCell();
    if (!url || !/^https?:\/\//i.test(url)) {
        cell.textContent = url || '—';
        return;
    }
    const link = document.createElement('a');
    link.href = url;
    if (link.protocol === 'https:' || link.protocol === 'http:') {
        link.textContent = link.hostname;
        cell.append(link);
    } else {
        cell.textContent = url;
    }
}

function renderComparison() {
    const tbody = el('comparison-rows');
    tbody.replaceChildren();
    if (!el('model').value) return;
    const modelState = {present: 'В каталоге', absent: 'Отсутствует', unknown: 'Охват неизвестен'};
    const latest = latestByService(rows, selectedServices);
    for (const row of sortComparison(latest, sortField, ascending)) {
        const tr = tbody.insertRow();
        for (const value of [row.service, money(row.input, row.currency), money(row.output, row.currency),
                row.observedAt?.replace('T', ' ').slice(0, 19) ?? '—', modelState[row.membership] ?? 'Нет снимка']) {
            tr.insertCell().textContent = value;
        }
        sourceCell(tr, row.source);
    }
    const currencies = new Set(latest.filter(row => row.input != null || row.output != null).map(row => row.currency));
    el('comparison-note').textContent = 'По одному снимку на сервис. Цены указаны за миллион токенов.'
        + (currencies.size > 1 ? ' При сортировке цен ставки сгруппированы по валюте.' : '');
}

function renderSelection() {
    const remaining = availableServices.filter(service => !selectedServices.includes(service));
    options(el('service-choice'), remaining, el('service-choice').value, 'Выберите сервис');
    el('add-all').disabled = !remaining.length || selectedServices.length >= MAX_SERVICES;
    el('service-choice').disabled = el('add-all').disabled;
    const list = el('selected-services');
    list.replaceChildren();
    for (const service of selectedServices) {
        const item = document.createElement('li');
        const label = document.createElement('label');
        const checkbox = document.createElement('input');
        checkbox.type = 'checkbox';
        checkbox.checked = graphServices.has(service);
        checkbox.disabled = !checkbox.checked && graphServices.size >= MAX_LINES;
        checkbox.setAttribute('aria-label', `На графике · ${service}`);
        checkbox.onchange = () => {
            if (checkbox.checked) graphServices.add(service);
            else graphServices.delete(service);
            renderSelection();
            chart();
        };
        label.append(checkbox, service);
        const remove = document.createElement('button');
        remove.type = 'button';
        remove.textContent = '×';
        remove.setAttribute('aria-label', `Убрать ${service} из сравнения`);
        remove.onclick = () => {
            selectedServices = selectedServices.filter(name => name !== service);
            graphServices.delete(service);
            renderSelection();
            refresh();
        };
        item.append(label, remove);
        list.append(item);
    }
    el('selection-status').textContent = selectedServices.length
        ? `В таблице: ${selectedServices.length}. На графике: ${graphServices.size} из ${MAX_LINES}.` : '';
}

function addServices(services, showOnGraph) {
    const remaining = availableServices.filter(service => !selectedServices.includes(service));
    for (const service of services.filter(name => remaining.includes(name)).slice(0, MAX_SERVICES - selectedServices.length)) {
        selectedServices.push(service);
        if (showOnGraph && graphServices.size < MAX_LINES) graphServices.add(service);
    }
    renderSelection();
    refresh();
}

function render(){
 const prev=new Map();el('rows').replaceChildren();el('legend').replaceChildren();
 for(const r of rows){const tr=document.createElement('tr'), p=prev.get(r.service), diff=[];
 if(p){if(p.membership!==r.membership)diff.push('Состав');if(p.membership==='present'&&r.membership==='present'){if(p.input!==r.input)diff.push('Вход');if(p.output!==r.output)diff.push('Выход');}}
 const state={absent:'Отсутствует',unknown:'Охват неизвестен'};
 for(const val of [r.observedAt.replace('T',' ').slice(0,19),r.service,r.model,money(r.input,r.currency),money(r.output,r.currency),diff.join(', ')||state[r.membership]||'—'])tr.insertCell().textContent=val;
 sourceCell(tr, r.source);
 prev.set(r.service,r);el('rows').append(tr);}
 el('json').disabled=el('csv').disabled=!rows.length;renderComparison();chart();
}
function download(kind){
 const cols=['taskId','observedAt','service','source','model','membership','currency','input','output',...(quote?['fxDate','rubPerUsd','fxSource']:[])];
 const cell=v=>{let s=String(v??'');if(/^[=+@\-\t\r]/.test(s))s="'"+s;return '"'+s.replaceAll('"','""')+'"';};
 const data=kind==='json'?JSON.stringify(rows,null,2):[cols.join(','),...rows.map(r=>cols.map(k=>cell(r[k])).join(','))].join('\r\n');
 const url=URL.createObjectURL(new Blob([data],{type:kind==='json'?'application/json':'text/csv;charset=utf-8'}));const a=document.createElement('a');a.href=url;a.download='observations.'+kind;a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
}
async function refresh(){
 const v=++version,q={services: [...selectedServices], from: el('from').value, to: el('to').value};
 rows=[];quote=null;el('insight').textContent='';render();el('fees').replaceChildren();el('status').textContent='Загрузка…';
 try{
 if (!q.from || !q.to || q.from > q.to) {
     el('status').textContent = 'Укажите начало и конец периода в хронологическом порядке.';
     return;
 }
 const models = await modelsForPeriod(q.from, q.to);
 if (v !== version) return;
 catalogue = groupModels(models);
 modelOptions();
 if (!q.services.length) {
     el('status').textContent = availableServices.length ? 'Добавьте сервисы для сравнения.' : 'В базе пока нет наблюдений.';
     return;
 }
 const model = el('model').value;
 const currency=el('currency').value;
 const requests = new Map();
 const servicesWithModel = catalogue.get(model);
 if (model) {
     for (const service of q.services) {
         const original = servicesWithModel?.get(service) ?? model;
         if (!requests.has(original)) requests.set(original, []);
         requests.get(original).push(service);
     }
 }
 const [series, fees] = await Promise.all([
     Promise.all([...requests].map(([original, services]) =>
         get(currency ? 'valued-series' : 'series', {...q, services, model: original, currency}))),
     get('tariffs', q)
 ]);
 const data = currency && series.length
     ? {quote: series[0].quote, rows: series.flatMap(result => result.rows)}
     : series.flat();
 if(v!==version)return;quote=data.quote??null;rows=quote?data.rows.map(r=>({...r,fxDate:quote.effectiveDate,rubPerUsd:quote.rubPerUsd,fxSource:quote.source})):data;rows.sort((a,b)=>Date.parse(a.observedAt)-Date.parse(b.observedAt)||a.taskId.localeCompare(b.taskId));render();el('status').textContent=rows.length?'Наблюдений за период: '+rows.length
     : model?'Нет наблюдений модели за период.':'Выберите модель для сравнения токенных тарифов.';
 if(quote)el('status').textContent+=' · Курс ЦБ на '+quote.effectiveDate+': '+quote.rubPerUsd+' RUB/USD';
 const audioUnits = {
     audio_input_minute: 'за минуту входного аудио',
     audio_output_minute: 'за минуту сгенерированного аудио'
 };
 for (const f of fees) {
     const line = document.createElement('div');
     const unit = Object.hasOwn(audioUnits, f.unit) ? audioUnits[f.unit] : f.unit;
     line.textContent = [f.service, f.item, money(f.amount, f.currency), unit, f.observedAt].join(' · ');
     el('fees').append(line);
 }
 if (!fees.length) el('fees').textContent = 'Нет тарифов за выбранный период.';
 }catch(e){if(v===version)el('status').textContent=e.message;}
}
el('filters').onsubmit = event => event.preventDefault();
for (const id of ['from', 'to', 'model', 'currency', 'catalogue-service']) el(id).onchange = () => refresh();
el('model-search').oninput = () => {
    const previous = el('model').value;
    modelOptions();
    if (previous !== el('model').value) refresh();
};
el('model-search').onkeydown = event => {
    if (event.key === 'Enter' && el('model').options.length === 2) {
        event.preventDefault();
        el('model').selectedIndex = 1;
        refresh();
    }
};
el('service-choice').onchange = () => addServices([el('service-choice').value], true);
el('add-all').onclick = () => addServices(availableServices, false);
el('add-matching-services').onclick = () => addServices([...(catalogue.get(el('model').value)?.keys() ?? [])], true);
el('direction').onchange = chart;
window.addEventListener('resize', chart);
for (const kind of ['csv', 'json']) el(kind).onclick = () => download(kind);
for (const button of document.querySelectorAll('[data-sort]')) {
    button.onclick = () => {
        ascending = sortField === button.dataset.sort ? !ascending : true;
        sortField = button.dataset.sort;
        for (const heading of document.querySelectorAll('#comparison-table th[aria-sort]')) heading.removeAttribute('aria-sort');
        button.closest('th').setAttribute('aria-sort', ascending ? 'ascending' : 'descending');
        renderComparison();
    };
}
try {
    availableServices = await get('services');
    renderRegionalAccess(el('regional-access'), availableServices);
    el('catalogue-service').replaceChildren(new Option('Все сервисы', ''),
        ...availableServices.map(service => new Option(service, service)));
    renderSelection();
    await refresh();
} catch (error) {
    el('status').textContent = error.message;
}

async function insight(action) {
 const v=version, points=rows.filter(r=>r.service===selectedServices[0]);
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
