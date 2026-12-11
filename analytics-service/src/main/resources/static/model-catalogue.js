// Match a direct developer's bare ID to its qualified ID only when the catalogue contains both.
const developerModels = {
    anthropic: /^claude-/,
    cohere: /^(command-|c4ai-aya-)/,
    google: /^gemini-/,
    mistral: /^(mistral-|ministral-|magistral-|codestral-)/,
    openai: /^(gpt-|o[134](?:-|$))/,
    xai: /^grok-/
};

export function groupModels(entries) {
    const qualified = new Set(entries.map(({model}) => model));
    const groups = new Map();
    for (const {service, model} of entries) {
        const developer = Object.hasOwn(developerModels, service) ? developerModels[service] : null;
        const candidate = service + '/' + model;
        const id = !model.includes('/') && developer?.test(model) && qualified.has(candidate)
            ? candidate : model;
        if (!groups.has(id)) groups.set(id, new Map());
        const services = groups.get(id);
        if (!services.has(service) || model === id) services.set(service, model);
    }
    return groups;
}
