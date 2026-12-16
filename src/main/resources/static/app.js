// Everything that comes from the server is added as text, never as HTML: an answer can contain text that a customer wrote.
const $ = id => document.getElementById(id);
const OUTCOMES = {
    NOT_ANSWERED: 'Not answered: the runbooks and live data do not cover this',
    WITHHELD: 'Answer withheld',
    REFUSED: 'Declined by the model'
};

const csrf = () => decodeURIComponent((document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]*)/) || [])[1] || '');

async function call(path, body) {
    const response = await fetch(path, body === undefined ? {} : {
        method: 'POST',
        headers: {'Content-Type': 'application/json', 'X-XSRF-TOKEN': csrf()},
        body: JSON.stringify(body)
    });
    if (response.status === 401) {
        location.href = '/'; // the session has ended: sign in again
        return new Promise(() => {});
    }
    const text = await response.text();
    const data = text ? JSON.parse(text) : null;
    if (!response.ok) {
        throw new Error(data?.detail || 'Something went wrong. Try again.');
    }
    return data;
}

function fillList(list, items, toText = x => x) {
    for (const item of items) {
        const li = document.createElement('li');
        li.textContent = toText(item);
        list.append(li);
    }
}

function pretty(text) {
    try {
        return JSON.stringify(JSON.parse(text), null, 2);
    } catch {
        return text;
    }
}

function show(question, a) {
    const card = $('answer-template').content.firstElementChild.cloneNode(true);
    const part = selector => card.querySelector(selector);
    part('.asked').textContent = question;
    part('.answer').textContent = a.answer;
    if (OUTCOMES[a.outcome]) part('.label').textContent = OUTCOMES[a.outcome]; else part('.label').remove();

    if (a.warnings.length) fillList(part('.warnings'), a.warnings); else part('.warnings').remove();
    if (a.nextSteps.length) fillList(part('.steps ol'), a.nextSteps); else part('.steps').remove();
    if (a.sources.length) {
        for (const source of a.sources) {
            const details = document.createElement('details');
            const summary = document.createElement('summary');
            summary.textContent = source.title;
            const pre = document.createElement('pre');
            pre.textContent = pretty(source.text);
            details.append(summary, pre);
            part('.sources').append(details);
        }
    } else {
        part('.sources').remove();
    }
    if (a.toolCalls.length) {
        part('.lookups summary').textContent = `Looked up ${a.toolCalls.length} ${a.toolCalls.length === 1 ? 'thing' : 'things'}`;
        fillList(part('.lookups ul'), a.toolCalls, c => `${c.tool}(${c.input})${c.ok ? '' : ' – failed'}`);
    } else {
        part('.lookups').remove();
    }
    part('.cost').textContent = `${a.seconds.toFixed(1)} s, ${(a.inputTokens + a.outputTokens).toLocaleString()} tokens`;
    for (const button of card.querySelectorAll('.rating button')) {
        button.addEventListener('click', async () => {
            try {
                await call(`/api/questions/${a.id}/feedback`, {helpful: button.dataset.helpful === 'true'});
                part('.rating').textContent = 'Thank you';
            } catch (e) {
                part('.rating').textContent = e.message;
            }
        });
    }
    $('answers').prepend(card);
}

$('form').addEventListener('submit', async event => {
    event.preventDefault();
    const question = $('question').value.trim();
    if (!question) return;
    $('ask').disabled = true;
    $('status').textContent = 'Looking into it. This can take up to a minute…';
    try {
        show(question, await call('/api/questions', {question}));
        $('question').value = '';
        $('status').textContent = '';
    } catch (e) {
        $('status').textContent = e.message;
    } finally {
        $('ask').disabled = false;
    }
});

for (const example of document.querySelectorAll('#examples button')) {
    example.addEventListener('click', () => {
        $('question').value = example.textContent;
        $('question').focus();
    });
}

call('/api/me').then(me => {
    $('user').textContent = `Signed in as ${me.name}`;
    $('setup').hidden = me.ready;
}).catch(e => $('status').textContent = e.message);
