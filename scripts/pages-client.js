export const manifest = await fetch('manifest.json', {cache:'no-store'}).then(r => {
    if (!r.ok) throw Error('Не удалось загрузить опубликованные данные.');
    return r.json();
});
const files = new Map();
function loadFile(path) {
    if (!files.has(path)) {
        const promise = fetch(path).then(async response => {
            if (!response.ok) throw Error('Не удалось загрузить опубликованные данные.');
            const bytes = response.body.pipeThrough(new DecompressionStream('gzip'));
            return new Response(bytes).json();
        });
        files.set(path, promise);
        promise.catch(() => files.delete(path));
    }
    return files.get(path);
}

async function load(service) {
    const path = manifest.files[service];
    return path ? loadFile(path) : [];
}
function range(rows,q) {
    if(q.from>q.to) throw Error('Начало периода должно предшествовать концу.');
    return rows.filter(r=>r.observed_at.slice(0,10)>=q.from&&r.observed_at.slice(0,10)<=q.to);
}
const numeric = value=>value==null?null:Number(value);
const order = (a,b)=>a.observedAt.localeCompare(b.observedAt)||a.taskId.localeCompare(b.taskId);
async function series(q) {
    const result=[];
    for (const service of [...new Set(q.services)]) {
        const snapshots=new Map();
        for(const row of range(await load(service),q)) {
            if(!snapshots.has(row.task_id))snapshots.set(row.task_id,{taskId:row.task_id,observedAt:row.observed_at,
                service,source:row.source,model:q.model,membership:row.complete_catalog?'absent':'unknown',
                currency:null,input:null,output:null});
            if(row.record_type==='model'&&row.item===q.model)Object.assign(snapshots.get(row.task_id),{
                membership:'present',currency:row.currency,input:numeric(row.input),output:numeric(row.output)});
        }
        result.push(...snapshots.values());
    }
    return result.sort(order);
}
export async function get(path,q={}) {
    if(path==='services')return Object.keys(manifest.files).sort();
    if(path==='models') {
        if (!q.services?.length && manifest.modelCatalogue) {
            if (q.from > q.to) throw Error('Начало периода должно предшествовать концу.');
            const catalogue = await loadFile(manifest.modelCatalogue);
            return Object.keys(catalogue).filter(model => catalogue[model].some(date => date >= q.from && date <= q.to));
        }
        const services = q.services?.length ? q.services : Object.keys(manifest.files);
        const rows=(await Promise.all([...new Set(services)].map(load))).flat();
        return [...new Set(range(rows,q).filter(r=>r.record_type==='model').map(r=>r.item))].sort();
    }
    if(path==='tariffs') {
        const rows=(await Promise.all([...new Set(q.services)].map(load))).flat();
        return range(rows,q).filter(r=>r.record_type==='tariff').map(r=>({taskId:r.task_id,service:r.service,item:r.item,
            amount:numeric(r.amount),currency:r.currency,unit:r.unit,observedAt:r.observed_at})).sort(order);
    }
    const rows=await series(q);
    if(path==='series')return rows;
    if(path==='valued-series') {
        const quote=manifest.rates.find(r=>r.date===q.to);
        if(!quote)throw Error('Курс на выбранную дату ещё не опубликован. Выберите исходную валюту.');
        const convert=(amount,currency)=>{
            if(amount==null||currency===q.currency)return amount;
            if(currency==='USD'&&q.currency==='RUB')return Number((amount*quote.rubPerUsd).toFixed(8));
            if(currency==='RUB'&&q.currency==='USD')return Number((amount/quote.rubPerUsd).toFixed(8));
            throw Error('Недоступная валютная пара.');
        };
        return {quote,rows:rows.map(r=>({...r,input:convert(r.input,r.currency),output:convert(r.output,r.currency),
            currency:r.currency?q.currency:null}))};
    }
    throw Error('Неизвестный запрос опубликованных данных.');
}
const labels={added:'Появление моделей',removed:'Удаление моделей',firstObserved:'Впервые наблюдаемые модели',
    notObserved:'Модели вне наблюдаемого списка',priceChanged:'Изменение тарифа',priceAvailable:'Появление цены',
    priceUnavailable:'Исчезновение цены'};
export async function insight(action,q) {
    if(action==='classify') {
        const saved=manifest.classifications.find(r=>r.snapshot===q.snapshot);
        if(!saved)throw Error('Классификация этого снимка ещё не сохранена. Доступна в полном стенде с LLM.');
        return saved;
    }
    const all=await load(q.service);
    const before=all.filter(r=>r.task_id===q.from&&r.record_type==='model');
    const after=all.filter(r=>r.task_id===q.to&&r.record_type==='model');
    const a=new Map(before.map(r=>[r.item,r])),b=new Map(after.map(r=>[r.item,r]));
    const counts={};
    const add=kind=>counts[kind]=(counts[kind]??0)+1;
    for(const name of new Set([...a.keys(),...b.keys()])) {
        const old=a.get(name),current=b.get(name);
        if(!old){add(before[0]?.complete_catalog?'added':'firstObserved');continue;}
        if(!current){add(after[0]?.complete_catalog?'removed':'notObserved');continue;}
        for(const field of ['input','output']) {
            if(field==='output'&&!(old.complete_catalog||old.output!=null))continue;
            if(field==='output'&&!(current.complete_catalog||current.output!=null))continue;
            if(old[field]==null&&current[field]==null)continue;
            if(old[field]!=null&&current[field]!=null&&numeric(old[field])===numeric(current[field])&&old.currency===current.currency)continue;
            add(old[field]==null?'priceAvailable':current[field]==null?'priceUnavailable':'priceChanged');
        }
    }
    const text=Object.entries(counts).map(([k,n])=>labels[k]+' ('+n+')').join('. ');
    return {summary:(text||'Между снимками не обнаружено изменений')+'. Сводка рассчитана по опубликованным снимкам.'};
}
