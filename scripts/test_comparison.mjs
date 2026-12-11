import test from 'node:test';
import assert from 'node:assert/strict';
import {DEFAULT_GAP_MS, filterModels, latestByService, priceSeries, sortComparison}
    from '../analytics-service/src/main/resources/static/comparison.js';

const row = (observedAt, input, overrides = {}) => ({
    taskId: observedAt, service: 'a', observedAt, input, currency: 'USD', ...overrides,
});

test('missing observations and unknown prices break a line, but zero is plotted', () => {
    const data = [
        row('2026-12-11T00:00:00Z', 1),
        row('2026-12-11T12:30:00Z', 0),
        row('2026-12-12T01:00:01Z', 2),
        row('2026-12-12T04:00:00Z', null),
        row('2026-12-12T06:00:00Z', 3),
    ];
    const {segments, gaps} = priceSeries(data, 'input', DEFAULT_GAP_MS);
    assert.deepEqual(segments.map(segment => segment.map(point => point.price)), [[1, 0], [2], [3]]);
    assert.deepEqual(gaps.map(pair => pair.map(point => point.price)), [[0, 2]]);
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

test('model search matches mixed case and all query terms across the catalogue', () => {
    const models = ['moonshotai/kimi-k3.1-pro', 'qwen/qwen4-max', 'qwen/qwen3.8-flash'];
    assert.deepEqual(filterModels(models, ' QWEN   max '), ['qwen/qwen4-max']);
    assert.deepEqual(filterModels(models, 'kimi PRO'), ['moonshotai/kimi-k3.1-pro']);
    assert.deepEqual(filterModels([...models, 'moonshotai/kimi-k2.6'], 'kimi-2.6'), ['moonshotai/kimi-k2.6']);
    assert.deepEqual(filterModels(models, '   '), models);
});

test('catalogue links a developer ID only to the same qualified model', async () => {
    const {groupModels} = await import('../analytics-service/src/main/resources/static/model-catalogue.js');
    const groups = groupModels([
        {service: 'anthropic', model: 'claude-fable-5'},
        {service: 'openrouter', model: 'anthropic/claude-fable-5'},
        {service: 'openrouter', model: 'anthropic/claude-fable-5:batch'},
        {service: 'openrouter', model: 'other/claude-fable-5'},
        {service: 'deepinfra', model: 'claude-fable-5'},
        {service: 'anthropic', model: 'claude-fable-5-1'}
    ]);
    assert.deepEqual([...groups.get('anthropic/claude-fable-5')], [
        ['anthropic', 'claude-fable-5'], ['openrouter', 'anthropic/claude-fable-5']
    ]);
    assert.equal(groups.size, 5);
});
