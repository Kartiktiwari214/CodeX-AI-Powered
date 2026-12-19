/**
 * CodeXExplainCode — Isolated frontend controller for Explain Code.
 * Renders all AI-generated text strictly using textContent (never innerHTML) to prevent XSS.
 * Never modifies existing editor code or interferes with Run/Reset/Clear/Intent Mode.
 */
window.CodeXExplainCode = (() => {
    const REQUEST_TIMEOUT_MS = 35000;
    const SECRET_REGEXES = [
        /AIza[0-9A-Za-z\-_]{20,}/,
        /sk-[0-9A-Za-z\-_]{20,}/,
        /AKIA[0-9A-Z]{16}/,
        /gh[pousr]_[0-9A-Za-z]{20,}/,
        /-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----/,
        /(api[_-]?key|secret[_-]?key|password|access[_-]?token)\s*[:=]\s*['"][^'"]{8,}['"]/i
    ];

    let getCodeFn = () => '';
    let getActiveLanguageFn = () => null;
    let showToastFn = () => {};

    let isBusy = false;
    let activeAbortController = null;
    let lastExplanation = null;
    let pendingForceRefresh = false;

    let els = {};

    function cacheElements() {
        els = {
            toolbarBtn: document.getElementById('explain-code-btn'),
            toolbarIdle: document.getElementById('explain-btn-idle'),
            toolbarLoading: document.getElementById('explain-btn-loading'),

            backdrop: document.getElementById('explain-mode-backdrop'),
            closeBtn: document.getElementById('explain-close-btn'),
            footerCloseBtn: document.getElementById('explain-footer-close-btn'),
            languageBadge: document.getElementById('explain-language-badge'),
            cacheBadge: document.getElementById('explain-cache-badge'),

            difficultySelect: document.getElementById('explain-difficulty-select'),
            responseLangSelect: document.getElementById('explain-lang-select'),
            generateBtn: document.getElementById('explain-generate-btn'),
            refreshBtn: document.getElementById('explain-refresh-btn'),

            secretWarning: document.getElementById('explain-secret-warning'),
            secretProceedBtn: document.getElementById('explain-secret-proceed-btn'),
            secretCancelBtn: document.getElementById('explain-secret-cancel-btn'),

            emptyState: document.getElementById('explain-empty-state'),
            loadingView: document.getElementById('explain-loading-view'),
            errorView: document.getElementById('explain-error-view'),
            errorTitle: document.getElementById('explain-error-title'),
            errorMessage: document.getElementById('explain-error-message'),
            retryBtn: document.getElementById('explain-retry-btn'),
            errorCloseBtn: document.getElementById('explain-error-close-btn'),

            resultView: document.getElementById('explain-result-view'),
            metaRow: document.getElementById('explain-meta-row'),
            summaryText: document.getElementById('explain-summary-text'),
            blocksContainer: document.getElementById('explain-blocks-container'),
            lineByLineSection: document.getElementById('explain-linebyline-section'),
            lineByLineContainer: document.getElementById('explain-linebyline-container'),
            conceptsContainer: document.getElementById('explain-concepts-container'),
            issuesList: document.getElementById('explain-issues-list'),
            complexitySection: document.getElementById('explain-complexity-section'),
            timeComplexity: document.getElementById('explain-time-complexity'),
            spaceComplexity: document.getElementById('explain-space-complexity'),
            interviewSection: document.getElementById('explain-interview-section'),
            interviewList: document.getElementById('explain-interview-list'),

            copyBtn: document.getElementById('explain-copy-btn')
        };
    }

    function detectPotentialSecret(code) {
        return SECRET_REGEXES.some((re) => re.test(code || ''));
    }

    function updateButtons() {
        const code = getCodeFn();
        const hasCode = Boolean(code && code.trim().length > 0);
        if (els.toolbarBtn) {
            els.toolbarBtn.disabled = isBusy || !hasCode;
        }
        if (els.toolbarIdle && els.toolbarLoading) {
            els.toolbarIdle.classList.toggle('d-none', isBusy);
            els.toolbarLoading.classList.toggle('d-none', !isBusy);
        }
        if (els.generateBtn) {
            els.generateBtn.disabled = isBusy || !hasCode;
        }
        if (els.refreshBtn) {
            els.refreshBtn.disabled = isBusy || !hasCode;
        }
        if (els.copyBtn) {
            els.copyBtn.disabled = !lastExplanation;
        }
    }

    function showView(mode) {
        if (!els.backdrop) {
            return;
        }
        els.backdrop.classList.remove('d-none');
        els.emptyState.classList.toggle('d-none', mode !== 'empty');
        els.loadingView.classList.toggle('d-none', mode !== 'loading');
        els.errorView.classList.toggle('d-none', mode !== 'error');
        els.resultView.classList.toggle('d-none', mode !== 'result');
        if (mode !== 'result') {
            els.cacheBadge.classList.add('d-none');
        }
    }

    function closePanel() {
        if (activeAbortController) {
            activeAbortController.abort();
            activeAbortController = null;
        }
        isBusy = false;
        if (els.secretWarning) {
            els.secretWarning.classList.add('d-none');
        }
        if (els.backdrop) {
            els.backdrop.classList.add('d-none');
        }
        updateButtons();
    }

    function showError(title, message) {
        els.errorTitle.textContent = title || 'Explanation Error';
        els.errorMessage.textContent = message || 'Unable to generate explanation.';
        showView('error');
    }

    function renderSections(container, sections) {
        container.textContent = '';
        const list = Array.isArray(sections) ? sections : [];
        for (const sec of list) {
            const card = document.createElement('div');
            card.className = 'explain-block-card';

            const head = document.createElement('div');
            head.className = 'explain-block-head';

            const title = document.createElement('span');
            title.className = 'explain-block-title';
            title.textContent = sec.title || 'Block';

            const range = document.createElement('span');
            range.className = 'explain-line-pill';
            range.textContent = sec.lineRange ? `Lines ${sec.lineRange}` : '-';

            head.appendChild(title);
            head.appendChild(range);

            const body = document.createElement('div');
            body.className = 'explain-block-text';
            body.textContent = sec.explanation || '';

            card.appendChild(head);
            card.appendChild(body);
            container.appendChild(card);
        }
    }

    function renderStringBullets(listEl, items, emptyFallback) {
        listEl.textContent = '';
        const list = Array.isArray(items) ? items : [];
        if (list.length === 0 && emptyFallback) {
            const li = document.createElement('li');
            li.className = 'text-muted-custom';
            li.textContent = emptyFallback;
            listEl.appendChild(li);
            return;
        }
        for (const text of list) {
            const li = document.createElement('li');
            li.textContent = text;
            listEl.appendChild(li);
        }
    }

    function renderResult(data) {
        lastExplanation = data;
        els.languageBadge.textContent = data.language || '--';
        els.cacheBadge.classList.toggle('d-none', !data.cacheHit);

        els.metaRow.textContent = '';
        const chips = [
            `Level: ${data.difficultyLevel || 'SIMPLE'}`,
            `Language: ${data.responseLanguage || 'ENGLISH'}`
        ];
        if (data.modelName) {
            chips.push(`Model: ${data.modelName}`);
        }
        if (typeof data.latencyMs === 'number') {
            chips.push(`${data.latencyMs} ms`);
        }
        for (const label of chips) {
            const span = document.createElement('span');
            span.className = 'explain-meta-chip';
            span.textContent = label;
            els.metaRow.appendChild(span);
        }

        els.summaryText.textContent = data.summary || '';
        renderSections(els.blocksContainer, data.blockExplanations);

        const lineItems = Array.isArray(data.lineByLineExplanations) ? data.lineByLineExplanations : [];
        if (lineItems.length > 0) {
            els.lineByLineSection.classList.remove('d-none');
            renderSections(els.lineByLineContainer, lineItems);
        } else {
            els.lineByLineSection.classList.add('d-none');
            els.lineByLineContainer.textContent = '';
        }

        els.conceptsContainer.textContent = '';
        for (const concept of (Array.isArray(data.keyConcepts) ? data.keyConcepts : [])) {
            const chip = document.createElement('span');
            chip.className = 'explain-concept-chip';
            chip.textContent = concept;
            els.conceptsContainer.appendChild(chip);
        }

        renderStringBullets(els.issuesList, data.potentialIssues, 'No obvious bugs or edge-case issues detected.');

        const hasComplexity = Boolean(data.timeComplexity || data.spaceComplexity);
        els.complexitySection.classList.toggle('d-none', !hasComplexity);
        if (hasComplexity) {
            els.timeComplexity.textContent = data.timeComplexity || 'N/A';
            els.spaceComplexity.textContent = data.spaceComplexity || 'N/A';
        }

        const questions = Array.isArray(data.interviewQuestions) ? data.interviewQuestions : [];
        els.interviewSection.classList.toggle('d-none', questions.length === 0);
        if (questions.length > 0) {
            renderStringBullets(els.interviewList, questions);
        }

        showView('result');
        updateButtons();
    }

    async function extractError(response) {
        try {
            const payload = await response.json();
            if (payload && payload.validationErrors) {
                return Object.values(payload.validationErrors).join(' ');
            }
            if (payload && payload.message) {
                return payload.message;
            }
        } catch (ignored) {
            // Non-JSON response
        }
        return `Request failed with HTTP ${response.status}.`;
    }

    function requestExplain(forceRefresh = false, bypassSecretWarning = false) {
        if (isBusy) {
            return;
        }
        const code = getCodeFn();
        const lang = getActiveLanguageFn();

        if (!code || !code.trim()) {
            showError('Empty Code', 'Please write code in the editor before clicking Explain Code.');
            return;
        }
        if (code.length > 10000) {
            showError('Code Too Large', `Code length (${code.length} chars) exceeds the 10,000-character limit.`);
            return;
        }
        if (!lang || !lang.key) {
            showError('Language Required', 'Select a programming language before explaining code.');
            return;
        }

        if (!bypassSecretWarning && detectPotentialSecret(code)) {
            pendingForceRefresh = forceRefresh;
            els.languageBadge.textContent = lang.displayName || lang.key.toUpperCase();
            els.secretWarning.classList.remove('d-none');
            showView(lastExplanation ? 'result' : 'empty');
            return;
        }

        els.secretWarning.classList.add('d-none');
        dispatchExplainRequest(code, lang, forceRefresh);
    }

    async function dispatchExplainRequest(code, lang, forceRefresh) {
        isBusy = true;
        updateButtons();
        els.languageBadge.textContent = lang.displayName || lang.key.toUpperCase();
        showView('loading');

        const controller = new AbortController();
        activeAbortController = controller;
        const timeoutId = window.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);

        try {
            const response = await fetch('/api/v1/code/explain', {
                method: 'POST',
                headers: {
                    Accept: 'application/json',
                    'Content-Type': 'application/json'
                },
                body: JSON.stringify({
                    code,
                    language: lang.key.toUpperCase(),
                    difficultyLevel: els.difficultySelect.value || 'SIMPLE',
                    responseLanguage: els.responseLangSelect.value || 'ENGLISH',
                    forceRefresh: Boolean(forceRefresh)
                }),
                signal: controller.signal
            });

            if (!response.ok) {
                const msg = await extractError(response);
                showError(`Explain Code Error (HTTP ${response.status})`, msg);
                return;
            }

            const data = await response.json();
            if (!data || typeof data.summary !== 'string' || !Array.isArray(data.blockExplanations)) {
                showError('Invalid Response', 'Received an unexpected explanation response structure.');
                return;
            }
            renderResult(data);
        } catch (err) {
            const isTimeout = err && err.name === 'AbortError';
            showError(
                isTimeout ? 'Request Timed Out' : 'Network Error',
                isTimeout
                    ? 'The explanation request timed out. Please retry.'
                    : (err && err.message ? err.message : 'Unable to reach Explain Code API.')
            );
        } finally {
            window.clearTimeout(timeoutId);
            if (activeAbortController === controller) {
                activeAbortController = null;
            }
            isBusy = false;
            updateButtons();
        }
    }

    function buildPlainTextCopy() {
        if (!lastExplanation) {
            return '';
        }
        const parts = [];
        parts.push(`CODE SUMMARY\n${lastExplanation.summary}`);
        if (Array.isArray(lastExplanation.blockExplanations) && lastExplanation.blockExplanations.length > 0) {
            parts.push('BLOCK-BY-BLOCK EXPLANATION\n' + lastExplanation.blockExplanations
                .map((b) => `- ${b.title} (Lines ${b.lineRange}): ${b.explanation}`)
                .join('\n'));
        }
        if (Array.isArray(lastExplanation.keyConcepts) && lastExplanation.keyConcepts.length > 0) {
            parts.push('KEY CONCEPTS\n' + lastExplanation.keyConcepts.join(', '));
        }
        if (Array.isArray(lastExplanation.potentialIssues) && lastExplanation.potentialIssues.length > 0) {
            parts.push('POTENTIAL ISSUES\n' + lastExplanation.potentialIssues.map((i) => `- ${i}`).join('\n'));
        }
        if (lastExplanation.timeComplexity || lastExplanation.spaceComplexity) {
            parts.push(`COMPLEXITY\nTime: ${lastExplanation.timeComplexity || 'N/A'}\nSpace: ${lastExplanation.spaceComplexity || 'N/A'}`);
        }
        if (Array.isArray(lastExplanation.interviewQuestions) && lastExplanation.interviewQuestions.length > 0) {
            parts.push('INTERVIEW QUESTIONS\n' + lastExplanation.interviewQuestions.map((q) => `- ${q}`).join('\n'));
        }
        return parts.join('\n\n');
    }

    async function copyExplanation() {
        const text = buildPlainTextCopy();
        if (!text) {
            return;
        }
        try {
            await navigator.clipboard.writeText(text);
            showToastFn('Explanation copied to clipboard.', 'success');
        } catch (err) {
            showToastFn('Failed to copy explanation.', 'error');
        }
    }

    function wireEvents() {
        if (els.toolbarBtn) {
            els.toolbarBtn.addEventListener('click', () => requestExplain(false));
        }
        if (els.generateBtn) {
            els.generateBtn.addEventListener('click', () => requestExplain(false));
        }
        if (els.refreshBtn) {
            els.refreshBtn.addEventListener('click', () => requestExplain(true));
        }
        if (els.retryBtn) {
            els.retryBtn.addEventListener('click', () => requestExplain(false));
        }
        if (els.secretProceedBtn) {
            els.secretProceedBtn.addEventListener('click', () => requestExplain(pendingForceRefresh, true));
        }
        if (els.secretCancelBtn) {
            els.secretCancelBtn.addEventListener('click', () => {
                els.secretWarning.classList.add('d-none');
            });
        }
        if (els.closeBtn) {
            els.closeBtn.addEventListener('click', closePanel);
        }
        if (els.footerCloseBtn) {
            els.footerCloseBtn.addEventListener('click', closePanel);
        }
        if (els.errorCloseBtn) {
            els.errorCloseBtn.addEventListener('click', closePanel);
        }
        if (els.copyBtn) {
            els.copyBtn.addEventListener('click', copyExplanation);
        }
        if (els.backdrop) {
            els.backdrop.addEventListener('click', (event) => {
                if (event.target === els.backdrop) {
                    closePanel();
                }
            });
        }
        document.addEventListener('keydown', (event) => {
            if (event.key === 'Escape' && els.backdrop && !els.backdrop.classList.contains('d-none')) {
                event.preventDefault();
                closePanel();
            }
        });
    }

    function init(options = {}) {
        getCodeFn = options.getCode || (() => '');
        getActiveLanguageFn = options.getActiveLanguage || (() => null);
        showToastFn = options.showToast || (() => {});
        cacheElements();
        wireEvents();
        updateButtons();
    }

    function onEditorChange() {
        updateButtons();
    }

    return {
        init,
        requestExplain,
        closePanel,
        onEditorChange,
        onLanguageChange: onEditorChange
    };
})();
