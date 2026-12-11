const sourceName = {
    openrouter: 'OpenRouter', deepinfra: 'DeepInfra', 'models-dev': 'Models.dev',
    huggingface: 'Hugging Face', veselo: 'Veselo',
};
const statusName = {complete: 'Все источники', partial: 'Часть источников', failed: 'Сбой'};
const modeName = {primary: 'По расписанию', recovery: 'Резервный', manual: 'Ручной'};
const dateFormat = new Intl.DateTimeFormat('ru', {
    timeZone: 'UTC', day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit',
});
const stamp = value => value ? dateFormat.format(new Date(value)) + ' UTC' : '—';

function ageText(milliseconds) {
    const minutes = Math.max(0, Math.floor(milliseconds / 60000));
    if (minutes < 60) return minutes + ' мин';
    if (minutes < 1440) return Math.floor(minutes / 60) + ' ч ' + (minutes % 60) + ' мин';
    return Math.floor(minutes / 1440) + ' д ' + Math.floor((minutes % 1440) / 60) + ' ч';
}

function cell(row, value) {
    const td = row.insertCell();
    td.textContent = value;
    return td;
}

function renderJournal(collection, limits, now) {
    const table = document.getElementById('collection-journal');
    table.replaceChildren();
    const journal = collection?.journal ?? [];
    if (!journal.length) return;
    const entries = new Map(journal.map(item => [Date.parse(item.slot), item]));
    const interval = limits.intervalSeconds * 1000;
    const offset = limits.offsetSeconds * 1000;
    const current = Math.floor((now - offset) / interval) * interval + offset;
    const earliest = Date.parse(journal[0].slot);
    const start = Math.max(earliest, current - 11 * interval);
    const slots = new Set([...entries.keys()].filter(slot => slot >= start && slot <= now));
    for (let slot = current; slot >= start; slot -= interval) slots.add(slot);
    for (const slot of [...slots].sort((a, b) => b - a).slice(0, 12)) {
        const item = entries.get(slot);
        const row = table.insertRow();
        cell(row, stamp(slot));
        cell(row, item ? modeName[item.mode] : '—');
        const status = item ? statusName[item.status]
            : slot < current ? 'Снимок пропущен'
            : now - slot >= limits.graceSeconds * 1000 ? 'Ожидает восстановления' : 'Ожидается сбор';
        cell(row, status);
        cell(row, item ? stamp(item.completedAt) : '—');
    }
}

export function renderFreshness(manifest, now = Date.now()) {
    const table = document.getElementById('source-freshness');
    if (!manifest.freshness || !table) return;
    table.replaceChildren();
    for (const source of manifest.freshness.sources) {
        const row = table.insertRow();
        const age = now - Date.parse(source.lastSuccessAt);
        const isOld = Number.isFinite(age) && age >= manifest.freshness.maxAgeSeconds * 1000;
        cell(row, sourceName[source.source]);
        cell(row, stamp(source.lastSuccessAt));
        cell(row, Number.isFinite(age) ? ageText(age) : '—');
        cell(row, !source.lastSuccessAt ? 'Нет данных' : isOld ? 'Устарели' : 'Актуальны')
            .className = !source.lastSuccessAt || isOld ? 'health-stale' : 'health-fresh';
        cell(row, source.lastAttemptStatus === 'failed' ? 'Ошибка'
            : source.lastAttemptStatus === 'persisted' ? 'Успешна' : '—');
    }
    const collection = manifest.collection;
    const prefix = collection?.status ? statusName[collection.status] + ' · ' : '';
    document.getElementById('published').textContent =
        prefix + 'Последний опубликованный сбор · ' + stamp(collection?.completedAt ?? manifest.generatedAt);
    renderJournal(collection, manifest.freshness, now);
}
