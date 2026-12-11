export const MAX_LINES = 6;
export const MAX_SERVICES = 50;
export const DEFAULT_GAP_MS = (12 * 60 + 30) * 60_000;

export function priceSeries(observations, direction, maxGap = DEFAULT_GAP_MS) {
    const segments = [];
    const gaps = [];
    let segment = [];
    for (const row of observations) {
        const time = Date.parse(row.observedAt);
        const price = row[direction];
        if (!Number.isFinite(price) || !Number.isFinite(time)) {
            if (segment.length) segments.push(segment);
            segment = [];
            continue;
        }
        const point = {time, price, currency: row.currency};
        const previous = segment.at(-1);
        if (previous && time - previous.time > maxGap) {
            segments.push(segment);
            gaps.push([previous, point]);
            segment = [];
        }
        segment.push(point);
    }
    if (segment.length) segments.push(segment);
    return {segments, gaps};
}

export function latestByService(observations, services) {
    const latest = new Map(services.map(service => [service, {service}]));
    for (const row of observations) {
        if (!latest.has(row.service)) continue;
        const previous = latest.get(row.service);
        const previousTime = Date.parse(previous.observedAt);
        const time = Date.parse(row.observedAt);
        if (!Number.isFinite(previousTime) || time > previousTime ||
                (time === previousTime && row.taskId > previous.taskId)) {
            latest.set(row.service, row);
        }
    }
    return [...latest.values()];
}

export function sortComparison(rows, field, ascending) {
    const sign = ascending ? 1 : -1;
    return [...rows].sort((a, b) => {
        const left = a[field], right = b[field];
        if (left == null || right == null) {
            if (left == null && right != null) return 1;
            if (right == null && left != null) return -1;
        } else if (field === 'input' || field === 'output') {
            // Different currencies form separate groups and cannot be ranked against each other.
            const currency = a.currency.localeCompare(b.currency);
            if (currency) return currency;
            if (left !== right) return sign * (left - right);
        } else {
            const comparison = field === 'observedAt'
                ? Date.parse(left) - Date.parse(right) : left.localeCompare(right);
            if (comparison) return sign * comparison;
        }
        return a.service.localeCompare(b.service);
    });
}

function modelTokens(value) {
    return value.toLowerCase().match(/[\p{L}]+|\d+(?:\.\d+)*/gu) ?? [];
}

export function filterModels(models, query) {
    const terms = modelTokens(query);
    if (!terms.length) return models;
    return models.filter(model => {
        const words = modelTokens(model);
        return terms.every(term => /^\d/.test(term)
            ? words.includes(term)
            : words.some(word => word.includes(term)));
    });
}
