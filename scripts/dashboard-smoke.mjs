// Windows acceptance check. Run from the repository root with Node 22+ and Microsoft Edge.
import {spawn} from 'node:child_process';
import fs from 'node:fs/promises';
import path from 'node:path';
import {setTimeout as delay} from 'node:timers/promises';

const base = process.env.ANALYTICS_URL || 'http://localhost:8083';
const folder = path.resolve('build/dashboard-check');
await fs.mkdir(folder,{recursive:true});
const profile = await fs.mkdtemp(path.join(folder,'edge-'));
const edge = process.env.EDGE_PATH || 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
const browser = spawn(edge,['--headless=new','--disable-gpu','--no-first-run','--disable-extensions',
    '--remote-debugging-port=0','--user-data-dir='+profile,'about:blank'],{windowsHide:true,stdio:'ignore'});
let socket;
async function until(fn, timeout=30000) {
    const end=Date.now()+timeout;
    while(Date.now()<end){const result=await fn();if(result)return result;await delay(200);}
    throw Error('Timed out waiting for '+fn.toString().slice(0,120));
}
try {
    const port=await until(async()=>{try{return (await fs.readFile(path.join(profile,'DevToolsActivePort'),'utf8')).split(/\r?\n/)[0];}catch{return false;}});
    const tabs=await (await fetch('http://127.0.0.1:'+port+'/json/list')).json();
    socket=new WebSocket(tabs.find(t=>t.type==='page').webSocketDebuggerUrl);
    await new Promise((ok,fail)=>{socket.onopen=ok;socket.onerror=fail;});
    let id=0;const pending=new Map();
    socket.onmessage=({data})=>{const m=JSON.parse(data),cb=pending.get(m.id);if(cb){pending.delete(m.id);if(m.error)cb.fail(Error(m.error.message));else cb.ok(m.result);}};
    const rpc=(method,params={})=>new Promise((ok,fail)=>{const n=++id;pending.set(n,{ok,fail});socket.send(JSON.stringify({id:n,method,params}));});
    const evaluate=async(expression)=>{const r=await rpc('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw Error(r.exceptionDetails.text);return r.result.value;};
    await rpc('Browser.setDownloadBehavior',{behavior:'allow',downloadPath:profile});
    await rpc('Page.navigate',{url:base});
    await until(()=>evaluate("document.querySelector('#model')?.options.length>1"));
    if (await evaluate("document.querySelectorAll('#selected-services li').length") !== 0) {
        throw Error('Services should be empty when the page opens');
    }
    const addService = service => evaluate(`
        document.querySelector('#service-choice').value = ${JSON.stringify(service)};
        document.querySelector('#service-choice').dispatchEvent(new Event('change'));
    `);
    const search = query => evaluate(`
        document.querySelector('#model-search').value = ${JSON.stringify(query)};
        document.querySelector('#model-search').dispatchEvent(new Event('input'));
        [...document.querySelector('#model').options].filter(option => option.value).map(option => option.value);
    `);
    const matches = await search('kimi-2.6');
    const selected = await evaluate("document.querySelector('#model').value");
    if (JSON.stringify(matches) !== JSON.stringify(['moonshotai/kimi-k2.6']) || selected !== matches[0]) {
        throw Error('Alias search did not select the unique model before adding any service');
    }
    if(process.env.DASHBOARD_CHECK_FRESHNESS==='1'){
        const entry = await evaluate("document.querySelector('script[type=module]').getAttribute('src')");
        if (!/^market-[a-f0-9]{16}\.js$/.test(entry)) throw Error('Entry module can be mixed with a cached deployment');
        const sources=await evaluate("[...document.querySelectorAll('#source-freshness tr')].map(r=>r.cells[0].textContent)");
        if(sources.length!==5 || !sources.includes('Models.dev'))throw Error('Missing source freshness rows');
        const journal=await evaluate("document.querySelectorAll('#collection-journal tr').length");
        if(!journal)throw Error('Missing collection journal');
        if (await evaluate("document.querySelector('.freshness-panel').open")) throw Error('Freshness starts expanded');
        await evaluate("document.querySelector('#freshness-heading').click()");
        if (!await evaluate("document.querySelector('.freshness-panel').open")) throw Error('Freshness could not be expanded');
        await evaluate("document.querySelector('#freshness-heading').click()");
        if (await evaluate("document.querySelector('.freshness-panel').open")) throw Error('Freshness could not be collapsed');
    }
    await addService('openrouter');
    await addService('deepinfra');
    if (process.env.DASHBOARD_CHECK_REGIONAL === '1') {
        const regional = await evaluate(`[...document.querySelectorAll('#regional-access tr')].map(r => ({
            product: r.cells[0].textContent,
            registration: r.cells[1].querySelector('a')?.href,
            payment: r.cells[2].querySelector('a')?.href,
            paymentText: r.cells[2].textContent,
            date: r.cells[3].textContent
        }))`);
        const openai = regional.find(row => row.product === 'OpenAI API');
        const deepinfra = regional.find(row => row.product === 'DeepInfra');
        const veselo = regional.find(row => row.product === 'Весело API');
        if (regional.length !== 12 || !regional.every(row => row.registration && row.payment && row.date)
                || !openai.paymentText.includes('не поддерживается') || !deepinfra.paymentText.includes('не подтверждена')
                || !veselo.paymentText.includes('СБП')) {
            throw Error('Regional access should show documented restrictions and leave unknown payment unconfirmed');
        }
        await until(() => evaluate("document.querySelector('#fees').textContent.includes('за минуту входного аудио')"));
        console.log('Regional evidence and normalized audio tariffs passed.');
    }
    await until(()=>evaluate("!document.querySelector('#csv').disabled && [...document.querySelectorAll('#rows tr')].some(r=>r.cells[2].textContent==='moonshotai/kimi-k2.6')"));
    await evaluate("document.querySelector('#currency').value='RUB';document.querySelector('#currency').dispatchEvent(new Event('change'))");
    await until(()=>evaluate("!document.querySelector('#csv').disabled && document.querySelector('#status').textContent.includes('RUB/USD')"));
    const count=await evaluate("document.querySelectorAll('#rows tr').length");
    for(const format of ['csv','json']){
        await evaluate("document.querySelector('#"+format+"').click()");
        const bytes=await until(async()=>{try{return await fs.readFile(path.join(profile,'observations.'+format),'utf8');}catch{return false;}});
        const exported=format==='json'?JSON.parse(bytes).length:bytes.trimEnd().split(/\r?\n/).length-1;
        if(exported!==count)throw Error(format+' row count mismatch');
    }
    if (process.env.DASHBOARD_CHECK_COMPARISON === '1') {
        const picked = await evaluate("document.querySelectorAll('#selected-services input:checked').length");
        if (picked !== 2) throw Error('Expected two explicitly selected series');
        await addService('togetherai');
        await until(() => evaluate("document.querySelectorAll('#comparison-rows tr').length === 3 && !document.querySelector('#csv').disabled"));
        if (!(await search('qwen4 max')).includes('qwen/qwen4-max')) throw Error('Model filter missed Qwen');
        await evaluate(`
            window.priceLineStrokes = 0;
            window.gapLineStrokes = 0;
            const context = document.querySelector('#graph').getContext('2d');
            const lineTo = context.lineTo;
            context.lineTo = function (...args) {
                if (context.getLineDash().length) window.gapLineStrokes++;
                else if (context.strokeStyle !== '#dde4dd') window.priceLineStrokes++;
                return lineTo.apply(this, args);
            };
            document.querySelector('#model').value = 'qwen/qwen4-max';
            document.querySelector('#model').dispatchEvent(new Event('change'));
        `);
        try {
            await until(() => evaluate("document.querySelectorAll('#legend span').length === 3 && window.priceLineStrokes > 0 && window.gapLineStrokes > 0"));
        } catch (error) {
            const graph = await evaluate(`({
                legend: document.querySelector('#legend').textContent,
                strokes: window.priceLineStrokes,
                gaps: window.gapLineStrokes,
                model: document.querySelector('#model').value,
                status: document.querySelector('#status').textContent,
            })`);
            const screenshot = await rpc('Page.captureScreenshot',{format:'png'});
            await fs.writeFile(path.join(folder, 'dashboard-failed.png'), Buffer.from(screenshot.data,'base64'));
            throw Error('Expected three plotted series with lines: ' + JSON.stringify(graph), {cause: error});
        }
        await evaluate("document.querySelector('[data-sort=input]').click()");
        const comparison = await evaluate(`[...document.querySelectorAll('#comparison-rows tr')].map(row =>
            Number(row.cells[1].textContent.replace(/[^0-9,]/g, '').replace(',', '.')))`);
        if (!comparison.every((price, i) => price > 0 && (i === 0 || price >= comparison[i - 1]))) {
            throw Error('Comparison prices were not sorted numerically');
        }
        await evaluate("document.querySelector('[data-sort=input]').click()");
        const descending = await evaluate("document.querySelector('[data-sort=input]').closest('th').getAttribute('aria-sort')");
        if (descending !== 'descending') throw Error('Price sort direction did not change');
        const available = await evaluate("document.querySelector('#service-choice').options.length - 1 + 3");
        await evaluate("document.querySelector('#add-all').click()");
        await until(() => evaluate(`document.querySelectorAll('#comparison-rows tr').length === ${available}
            && document.querySelectorAll('#legend span').length === 3 && !document.querySelector('#csv').disabled`));
        if (await evaluate("document.querySelectorAll('#selected-services input:checked').length") !== 3) {
            throw Error('Adding all to the table changed the graph selection');
        }
        console.log('Three plotted services, numeric sorting and full comparison table passed.');
        await evaluate("document.querySelector('#graph').closest('section').scrollIntoView()");
    }
    const screenshot=await rpc('Page.captureScreenshot',{format:'png'});
    await fs.writeFile(path.join(folder,'dashboard.png'),Buffer.from(screenshot.data,'base64'));
    await evaluate(`while (document.querySelector('#selected-services button')) {
        document.querySelector('#selected-services button').click();
    }`);
    await until(() => evaluate("document.querySelector('#status').textContent.includes('Добавьте сервисы')"));
    if (!(await search('kimi-2.6')).includes('moonshotai/kimi-k2.6') ||
        await evaluate("document.querySelector('#model').value") !== 'moonshotai/kimi-k2.6') {
        throw Error('Models disappeared after removing all services');
    }
    console.log('Empty selection, model search, RUB valuation and both downloads passed. Rows: '+count);
    if (process.env.DASHBOARD_CHECK_CATALOGUE === '1') {
        await search('claude-falbe-5');
        if (await evaluate("document.querySelector('#model').value") !== 'anthropic/claude-fable-5') {
            throw Error('Claude Fable aliases were not grouped');
        }
        const matches = await evaluate("[...document.querySelectorAll('#model-services button')].map(button => button.dataset.service)");
        if (!matches.includes('anthropic') || !matches.includes('openrouter')) throw Error('Matching services were not discovered');
        await evaluate("document.querySelector('#add-matching-services').click()");
        await until(() => evaluate(`{
            const ids = [...document.querySelectorAll('#rows tr')].map(row => row.cells[1].textContent + ':' + row.cells[2].textContent);
            ids.includes('anthropic:claude-fable-5') && ids.includes('openrouter:anthropic/claude-fable-5');
        }`));
        await evaluate("document.querySelector('#catalogue-service').value='anthropic';document.querySelector('#catalogue-service').dispatchEvent(new Event('change'))");
        const catalogue = await search('');
        if (!catalogue.includes('anthropic/claude-fable-5') || catalogue.includes('moonshotai/kimi-k2.6')) {
            throw Error('Service catalogue did not filter the models');
        }
        console.log('Claude Fable aliases, comparisons and catalogue browsing passed.');
    }
    await rpc('Browser.close');
} finally { socket?.close(); browser.kill(); }
