const reviewedOn = '2026-12-11';
const policies = {
    openai: {
        product: 'OpenAI API',
        registration: ['Регион не поддерживается', 'https://help.openai.com/en/articles/7947663-chatgpt-and-openai-api-supported-countries-and-territories'],
        payment: ['Карта банка РФ не поддерживается', 'https://help.openai.com/en/articles/7232916-why-was-my-credit-card-declined']
    },
    anthropic: {
        product: 'Claude API',
        registration: ['Регион не поддерживается', 'https://www.anthropic.com/legal/supported-regions'],
        payment: ['Карта банка РФ не поддерживается', 'https://support.claude.com/en/articles/9402418-why-was-my-card-declined']
    },
    google: {
        product: 'Google Gemini API',
        registration: ['Регион не поддерживается в Gemini API', 'https://ai.google.dev/gemini-api/docs/available-regions'],
        payment: ['Новые аккаунты Cloud Billing из РФ приостановлены', 'https://docs.cloud.google.com/billing/docs/resources/currency']
    },
    veselo: {
        product: 'Весело API',
        registration: ['Доступ описан для пользователей из РФ', 'https://veselo.ai/docs'],
        payment: ['Поддерживаются карта банка РФ и СБП', 'https://veselo.ai/models']
    },
    openrouter: {
        product: 'OpenRouter',
        registration: ['Россия не указана в проверенных условиях', 'https://openrouter.ai/terms'],
        payment: ['Карта РФ не подтверждена · оплата через Stripe', 'https://openrouter.ai/terms']
    },
    deepinfra: {
        product: 'DeepInfra',
        registration: ['Регистрация из РФ не подтверждена · действуют экспортные ограничения', 'https://deepinfra.com/terms'],
        payment: ['Карта РФ не подтверждена', 'https://deepinfra.com/pricing']
    },
    huggingface: {
        product: 'Hugging Face Hub',
        registration: ['Россия не указана в проверенных условиях', 'https://huggingface.co/terms-of-service'],
        payment: ['Карта РФ не подтверждена', 'https://huggingface.co/docs/hub/billing']
    },
    mistral: {
        product: 'Mistral AI Studio',
        registration: ['Россия не указана в проверенных условиях', 'https://legal.mistral.ai/terms/additional-terms/'],
        payment: ['Карта РФ не подтверждена', 'https://legal.mistral.ai/terms/additional-terms/']
    },
    cohere: {
        product: 'Cohere API',
        registration: ['Регистрация из РФ не подтверждена · действуют экспортные ограничения', 'https://cohere.com/terms-of-use'],
        payment: ['Карта РФ не подтверждена', 'https://cohere.com/terms-of-use']
    },
    togetherai: {
        product: 'Together AI',
        registration: ['Россия не указана в проверенных условиях', 'https://www.together.ai/terms-of-service'],
        payment: ['Карта РФ не подтверждена', 'https://support.together.ai/articles/7048797576-what-payment-methods-are-accepted']
    },
    'fireworks-ai': {
        product: 'Fireworks AI',
        registration: ['Россия не указана в проверенных условиях', 'https://fireworks.ai/terms-of-service'],
        payment: ['Карта РФ не подтверждена', 'https://fireworks.ai/privacy-policy']
    },
    xai: {
        product: 'Grok API',
        registration: ['Россия не указана в проверенных условиях', 'https://x.ai/legal/terms-of-service-enterprise'],
        payment: ['Карта РФ не подтверждена', 'https://docs.x.ai/developers/pricing']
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
        row.insertCell().textContent = policy ? reviewedOn : '—';
    }
}
