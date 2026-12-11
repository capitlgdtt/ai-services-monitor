import test from 'node:test';
import assert from 'node:assert/strict';
import {DEFAULT_GAP_MS, latestByService, priceSegments, sortComparison}
    from '../analytics-service/src/main/resources/static/comparison.js';

const row = (observedAt, input, overrides = {}) => ({
    taskId: observedAt, service: 'a', observedAt, input, currency: 'USD', ...overrides,
});

test('missing observations and unknown prices break a line, but zero is plotted', () => {
    const data = [
        row('2026-12-11T00:00:00Z', 1),
        row('2026-12-11T06:30:00Z', 0),
        row('2026-12-11T13:00:01Z', 2),
        row('2026-12-11T17:00:00Z', null),
        row('2026-12-11T18:00:00Z', 3),
    ];
    const segments = priceSegments(data, 'input', DEFAULT_GAP_MS);
    assert.deepEqual(segments.map(segment => segment.map(point => point.price)), [[1, 0], [2], [3]]);
});

test('uses the latest snapshot even when its model price is absent', () => {
    const old = row('2026-12-11T00:00:00Z', 1);
    const latest = row('2026-12-11T06:30:00Z', null, {membership: 'absent'});
    assert.deepEqual(latestByService([latest, old], ['a', 'b']), [latest, {service: 'b'}]);
});

test('sorts numerically within currencies and keeps missing prices last in both directions', () => {
    const rows = [
        {service: 'c', currency: 'USD', input: 10},
        {service: 'b', currency: 'USD', input: 2},
        {service: 'a', currency: 'RUB', input: 20},
        {service: 'x', currency: 'USD', input: null},
    ];
    assert.deepEqual(sortComparison(rows, 'input', true).map(r => r.service), ['a', 'b', 'c', 'x']);
    assert.deepEqual(sortComparison(rows, 'input', false).map(r => r.service), ['a', 'c', 'b', 'x']);
});
