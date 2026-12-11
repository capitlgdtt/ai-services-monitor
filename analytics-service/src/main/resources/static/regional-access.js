const policies = {
    openai: {
        product: 'OpenAI API',
        checkedAt: '2026-12-11',
        registration: ['Регион не поддерживается', 'https://help.openai.com/en/articles/7947663-chatgpt-and-openai-api-supported-countries-and-territories'],
        payment: ['Карта банка РФ не поддерживается', 'https://help.openai.com/en/articles/7232916-why-was-my-credit-card-declined']
    },
    anthropic: {
        product: 'Claude API',
        checkedAt: '2026-12-11',
        registration: ['Регион не поддерживается', 'https://platform.claude.com/docs/en/api/supported-regions']
    }
};

export function renderRegionalAccess(body, services) {
    body.replaceChildren();
    for (const service of services) {
        const policy = Object.hasOwn(policies, service) ? policies[service] : null;
        const row = body.insertRow();
        row.insertCell().textContent = policy?.product ?? service;
        for (const evidence of [policy?.registration, policy?.payment]) {
            const cell = row.insertCell();
            if (!evidence) {
                cell.textContent = 'Не подтверждено';
                continue;
            }
            const link = document.createElement('a');
            [link.textContent, link.href] = evidence;
            cell.append(link);
        }
        row.insertCell().textContent = policy?.checkedAt ?? '—';
    }
}
