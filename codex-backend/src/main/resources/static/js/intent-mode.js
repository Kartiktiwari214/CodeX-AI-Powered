/**
 * CodeXIntentMode — AI-powered code complexity analysis, optimization drawer,
 * explicit state machine (IDLE / LOADING / SUCCESS / ERROR), line-level diff viewer,
 * stale-snapshot protection, and undo-safe editor replacement.
 */
window.CodeXIntentMode = (() => {
    const SUPPORTED_KEYS = new Set(['java', 'c', 'cpp', 'python']);
    const REQUEST_TIMEOUT_MS = 35000;

    const STATES = {
        IDLE: 'IDLE',
        LOADING: 'LOADING',
        SUCCESS: 'SUCCESS',
        ERROR: 'ERROR'
    };

    let state = STATES.IDLE;
    let diffMode = 'split';
    let maxAiSourceBytes = 32768;

    let getCodeFn = () => '';
    let getActiveLanguageFn = () => null;
    let applyCodeFn = () => false;
    let showToastFn = () => {};

    let activeRequestId = 0;
    let activeAbortController = null;
    let requestSnapshot = null;
    let lastResult = null;
    let isDirtySinceSnapshot = false;

    const textEncoder = new TextEncoder();

    // DOM elements initialized inside init()
    let els = {};

    function cacheElements() {
        els = {
            btn: document.getElementById('intent-mode-btn'),
            btnIdle: document.getElementById('intent-btn-idle'),
            btnLoading: document.getElementById('intent-btn-loading'),

            backdrop: document.getElementById('intent-mode-backdrop'),
            panel: document.getElementById('intent-mode-panel'),
            closeBtn: document.getElementById('intent-close-btn'),
            languageBadge: document.getElementById('intent-language-badge'),
            optimalBadge: document.getElementById('intent-optimal-badge'),

            staleWarning: document.getElementById('intent-stale-warning'),
            staleWarningText: document.getElementById('intent-stale-warning-text'),

            loadingView: document.getElementById('intent-loading-view'),
            loadingTitle: document.getElementById('intent-loading-title'),
            loadingSubtitle: document.getElementById('intent-loading-subtitle'),

            errorView: document.getElementById('intent-error-view'),
            errorTitle: document.getElementById('intent-error-title'),
            errorMessage: document.getElementById('intent-error-message'),
            retryBtn: document.getElementById('intent-retry-btn'),
            errorDiscardBtn: document.getElementById('intent-error-discard-btn'),

            successView: document.getElementById('intent-success-view'),
            improvementChip: document.getElementById('intent-improvement-chip'),
            origTime: document.getElementById('intent-orig-time'),
            optTime: document.getElementById('intent-opt-time'),
            origSpace: document.getElementById('intent-orig-space'),
            optSpace: document.getElementById('intent-opt-space'),
            assumptions: document.getElementById('intent-complexity-assumptions'),

            diffContainer: document.getElementById('intent-diff-container'),
            diffTabButtons: Array.from(document.querySelectorAll('.diff-tab-btn')),

            detailsList: document.getElementById('intent-details-list'),
            limitationsWrapper: document.getElementById('intent-limitations-wrapper'),
            limitationsList: document.getElementById('intent-limitations-list'),

            footer: document.getElementById('intent-drawer-footer'),
            confirmBar: document.getElementById('intent-apply-confirm-bar'),
            confirmMsg: document.getElementById('intent-apply-confirm-msg'),
            confirmApplyBtn: document.getElementById('intent-confirm-apply-btn'),
            cancelApplyBtn: document.getElementById('intent-cancel-apply-btn'),

            applyBtn: document.getElementById('intent-apply-btn'),
            copyBtn: document.getElementById('intent-copy-btn'),
            discardBtn: document.getElementById('intent-discard-btn')
        };
    }

    function normalizeLineEndings(value) {
        return (value || '').replace(/\r\n/g, '\n');
    }

    function byteLength(text) {
        return textEncoder.encode(text || '').length;
    }

    function escapeHtml(value) {
        return String(value ?? '')
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;');
    }

    function updateToolbarButton() {
        if (!els.btn) {
            return;
        }
        const code = getCodeFn();
        const hasCode = Boolean(code && code.trim().length > 0);
        const busy = state === STATES.LOADING;

        els.btn.disabled = busy || !hasCode;
        if (els.btnIdle && els.btnLoading) {
            els.btnIdle.classList.toggle('d-none', busy);
            els.btnLoading.classList.toggle('d-none', !busy);
        }
        if (!hasCode) {
            els.btn.title = 'Please write code before using Intent Mode';
        } else {
            els.btn.title = 'Analyze Big-O complexity and optimize code with AI Intent Mode (Java, C, C++, Python)';
        }
    }

    function refreshStaleWarning() {
        if (!els.staleWarning || !requestSnapshot || (state !== STATES.LOADING && state !== STATES.SUCCESS)) {
            if (els.staleWarning) {
                els.staleWarning.classList.add('d-none');
            }
            isDirtySinceSnapshot = false;
            return;
        }

        const currentCode = normalizeLineEndings(getCodeFn());
        const snapshotCode = normalizeLineEndings(requestSnapshot.code);
        const currentLang = getActiveLanguageFn();
        const currentLangKey = currentLang ? currentLang.key : null;

        const codeChanged = currentCode !== snapshotCode;
        const langChanged = Boolean(currentLangKey && currentLangKey !== requestSnapshot.languageKey);

        isDirtySinceSnapshot = codeChanged || langChanged;
        els.staleWarning.classList.toggle('d-none', !isDirtySinceSnapshot);

        if (langChanged && codeChanged) {
            els.staleWarningText.textContent = `Editor code and language changed (${requestSnapshot.languageDisplay} -> ${currentLang.displayName}) while analyzing. Review before applying.`;
        } else if (langChanged) {
            els.staleWarningText.textContent = `Language changed from ${requestSnapshot.languageDisplay} to ${currentLang.displayName}. This result belongs to ${requestSnapshot.languageDisplay}.`;
        } else if (codeChanged) {
            els.staleWarningText.textContent = 'You edited code in the editor during optimization. Confirm carefully before applying so newer edits are not lost.';
        }
    }

    function setState(nextState, payload = {}) {
        state = nextState;
        updateToolbarButton();

        if (!els.backdrop) {
            return;
        }

        if (nextState === STATES.IDLE) {
            els.backdrop.classList.add('d-none');
            els.loadingView.classList.add('d-none');
            els.errorView.classList.add('d-none');
            els.successView.classList.add('d-none');
            els.footer.classList.add('d-none');
            els.confirmBar.classList.add('d-none');
            els.optimalBadge.classList.add('d-none');
            els.staleWarning.classList.add('d-none');
            return;
        }

        els.backdrop.classList.remove('d-none');

        if (nextState === STATES.LOADING) {
            els.loadingView.classList.remove('d-none');
            els.errorView.classList.add('d-none');
            els.successView.classList.add('d-none');
            els.footer.classList.add('d-none');
            els.confirmBar.classList.add('d-none');
            els.optimalBadge.classList.add('d-none');
            els.languageBadge.textContent = payload.languageDisplay || '--';
            els.loadingTitle.textContent = `Analyzing ${payload.languageDisplay || 'source'} code...`;
            els.loadingSubtitle.textContent = 'Calculating Big-O complexities and safe algorithmic improvements';
            refreshStaleWarning();
            return;
        }

        if (nextState === STATES.ERROR) {
            els.loadingView.classList.add('d-none');
            els.errorView.classList.remove('d-none');
            els.successView.classList.add('d-none');
            els.footer.classList.add('d-none');
            els.confirmBar.classList.add('d-none');
            els.optimalBadge.classList.add('d-none');
            els.languageBadge.textContent = payload.languageDisplay || '--';
            els.errorTitle.textContent = payload.title || 'Intent Mode Error';
            els.errorMessage.textContent = payload.message || 'Unable to optimize code right now.';
            if (els.retryBtn) {
                els.retryBtn.classList.toggle('d-none', payload.allowRetry === false);
            }
            return;
        }

        if (nextState === STATES.SUCCESS) {
            els.loadingView.classList.add('d-none');
            els.errorView.classList.add('d-none');
            els.successView.classList.remove('d-none');
            els.footer.classList.remove('d-none');
            els.confirmBar.classList.add('d-none');
            renderSuccessPayload(payload.result);
            refreshStaleWarning();
        }
    }

    function renderSuccessPayload(result) {
        if (!result) {
            return;
        }
        lastResult = result;
        if (els.languageBadge) {
            els.languageBadge.textContent = requestSnapshot ? requestSnapshot.languageDisplay : (result.language || '--');
        }

        const isOptimal = Boolean(result.isAlreadyOptimal);
        els.optimalBadge.classList.toggle('d-none', !isOptimal);
        els.applyBtn.disabled = isOptimal;
        els.applyBtn.title = isOptimal
            ? 'Code is already optimal — no replacement needed'
            : 'Replace editor code with optimized version (supports Ctrl+Z undo)';

        els.origTime.textContent = result.originalComplexity?.time || '--';
        els.optTime.textContent = result.optimizedComplexity?.time || '--';
        els.origSpace.textContent = result.originalComplexity?.space || '--';
        els.optSpace.textContent = result.optimizedComplexity?.space || '--';

        if (els.improvementChip) {
            if (isOptimal) {
                els.improvementChip.textContent = 'Already Optimal';
                els.improvementChip.className = 'intent-status-note intent-status-optimal';
                els.improvementChip.classList.remove('d-none');
            } else {
                const timeChanged = els.origTime.textContent !== els.optTime.textContent;
                const spaceChanged = els.origSpace.textContent !== els.optSpace.textContent;
                els.improvementChip.textContent = (timeChanged || spaceChanged)
                    ? 'Complexity Improved'
                    : 'Micro-Optimized';
                els.improvementChip.className = 'intent-status-note intent-status-improved';
                els.improvementChip.classList.remove('d-none');
            }
        }

        if (result.complexityAssumptions) {
            els.assumptions.textContent = `Assumptions: ${result.complexityAssumptions}`;
            els.assumptions.classList.remove('d-none');
        } else {
            els.assumptions.classList.add('d-none');
        }

        renderBullets(els.detailsList, result.optimizationDetails);

        const limitations = Array.isArray(result.tradeOffsAndLimitations)
            ? result.tradeOffsAndLimitations
            : [];
        if (limitations.length > 0) {
            els.limitationsWrapper.classList.remove('d-none');
            renderBullets(els.limitationsList, limitations);
        } else {
            els.limitationsWrapper.classList.add('d-none');
            els.limitationsList.innerHTML = '';
        }

        // Responsive default: prefer unified diff on small viewports if user hasn't picked a tab yet
        renderDiffView();
    }

    function renderBullets(listElement, items) {
        listElement.innerHTML = '';
        const entries = Array.isArray(items) ? items : [];
        for (const text of entries) {
            const li = document.createElement('li');
            li.textContent = text;
            listElement.appendChild(li);
        }
    }

    /**
     * Computes LCS-based line diff operations and pairs adjacent removed+added lines as 'modified'.
     */
    function computeLineDiff(originalText, optimizedText) {
        const oldLines = normalizeLineEndings(originalText).split('\n');
        const newLines = normalizeLineEndings(optimizedText).split('\n');

        const n = oldLines.length;
        const m = newLines.length;
        const rawOps = [];

        if (n * m > 250000) {
            // Bounded fallback for very large files to keep UI instantaneous
            const max = Math.max(n, m);
            for (let i = 0; i < max; i++) {
                if (i < n && i < m && oldLines[i] === newLines[i]) {
                    rawOps.push({ type: 'context', oldLine: oldLines[i], newLine: newLines[i], oldNum: i + 1, newNum: i + 1 });
                } else {
                    if (i < n) {
                        rawOps.push({ type: 'removed', oldLine: oldLines[i], oldNum: i + 1 });
                    }
                    if (i < m) {
                        rawOps.push({ type: 'added', newLine: newLines[i], newNum: i + 1 });
                    }
                }
            }
        } else {
            const dp = Array.from({ length: n + 1 }, () => new Int32Array(m + 1));
            for (let i = n - 1; i >= 0; i--) {
                for (let j = m - 1; j >= 0; j--) {
                    if (oldLines[i] === newLines[j]) {
                        dp[i][j] = dp[i + 1][j + 1] + 1;
                    } else {
                        dp[i][j] = dp[i + 1][j] >= dp[i][j + 1] ? dp[i + 1][j] : dp[i][j + 1];
                    }
                }
            }

            let i = 0;
            let j = 0;
            while (i < n && j < m) {
                if (oldLines[i] === newLines[j]) {
                    rawOps.push({ type: 'context', oldLine: oldLines[i], newLine: newLines[j], oldNum: i + 1, newNum: j + 1 });
                    i++;
                    j++;
                } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                    rawOps.push({ type: 'removed', oldLine: oldLines[i], oldNum: i + 1 });
                    i++;
                } else {
                    rawOps.push({ type: 'added', newLine: newLines[j], newNum: j + 1 });
                    j++;
                }
            }
            while (i < n) {
                rawOps.push({ type: 'removed', oldLine: oldLines[i], oldNum: i + 1 });
                i++;
            }
            while (j < m) {
                rawOps.push({ type: 'added', newLine: newLines[j], newNum: j + 1 });
                j++;
            }
        }

        // Pair consecutive removed + added runs into 'modified' rows for crisp side-by-side readability
        const rows = [];
        let idx = 0;
        while (idx < rawOps.length) {
            if (rawOps[idx].type === 'context') {
                rows.push(rawOps[idx]);
                idx++;
                continue;
            }
            const removedRun = [];
            while (idx < rawOps.length && rawOps[idx].type === 'removed') {
                removedRun.push(rawOps[idx]);
                idx++;
            }
            const addedRun = [];
            while (idx < rawOps.length && rawOps[idx].type === 'added') {
                addedRun.push(rawOps[idx]);
                idx++;
            }
            const pairCount = Math.min(removedRun.length, addedRun.length);
            for (let p = 0; p < pairCount; p++) {
                rows.push({
                    type: 'modified',
                    oldLine: removedRun[p].oldLine,
                    newLine: addedRun[p].newLine,
                    oldNum: removedRun[p].oldNum,
                    newNum: addedRun[p].newNum
                });
            }
            for (let r = pairCount; r < removedRun.length; r++) {
                rows.push(removedRun[r]);
            }
            for (let a = pairCount; a < addedRun.length; a++) {
                rows.push(addedRun[a]);
            }
        }

        return rows;
    }

    function renderDiffView() {
        if (!els.diffContainer || !lastResult || !requestSnapshot) {
            return;
        }
        const originalCode = requestSnapshot.code || '';
        const optimizedCode = lastResult.optimizedCode || '';

        if (diffMode === 'original') {
            renderSingleCodeView(originalCode, 'Original Code');
            return;
        }
        if (diffMode === 'optimized') {
            renderSingleCodeView(optimizedCode, 'Optimized Code');
            return;
        }

        const rows = computeLineDiff(originalCode, optimizedCode);
        if (diffMode === 'unified') {
            renderUnifiedDiff(rows);
        } else {
            renderSplitDiff(rows);
        }
    }

    function renderSingleCodeView(codeText, label) {
        const lines = normalizeLineEndings(codeText).split('\n');
        const rowsHtml = lines.map((line, i) => `
            <tr class="diff-row diff-row-context">
                <td class="diff-ln">${i + 1}</td>
                <td class="diff-code">${escapeHtml(line)}</td>
            </tr>
        `).join('');

        els.diffContainer.innerHTML = `
            <div class="diff-single-header">${escapeHtml(label)}</div>
            <div class="diff-scroll">
                <table class="diff-table"><tbody>${rowsHtml}</tbody></table>
            </div>
        `;
    }

    function renderSplitDiff(rows) {
        const bodyHtml = rows.map((row) => {
            if (row.type === 'context') {
                return `
                    <tr class="diff-row">
                        <td class="diff-ln diff-side-context">${row.oldNum}</td>
                        <td class="diff-code diff-side-context">${escapeHtml(row.oldLine)}</td>
                        <td class="diff-ln diff-side-context diff-split-divider">${row.newNum}</td>
                        <td class="diff-code diff-side-context">${escapeHtml(row.newLine)}</td>
                    </tr>`;
            }
            if (row.type === 'modified') {
                return `
                    <tr class="diff-row">
                        <td class="diff-ln diff-line-modified-old">${row.oldNum}</td>
                        <td class="diff-code diff-line-modified-old"><span class="diff-sigil">~</span>${escapeHtml(row.oldLine)}</td>
                        <td class="diff-ln diff-line-modified-new diff-split-divider">${row.newNum}</td>
                        <td class="diff-code diff-line-modified-new"><span class="diff-sigil">~</span>${escapeHtml(row.newLine)}</td>
                    </tr>`;
            }
            if (row.type === 'removed') {
                return `
                    <tr class="diff-row">
                        <td class="diff-ln diff-line-removed">${row.oldNum}</td>
                        <td class="diff-code diff-line-removed"><span class="diff-sigil">-</span>${escapeHtml(row.oldLine)}</td>
                        <td class="diff-ln diff-line-empty diff-split-divider"></td>
                        <td class="diff-code diff-line-empty"></td>
                    </tr>`;
            }
            return `
                <tr class="diff-row">
                    <td class="diff-ln diff-line-empty"></td>
                    <td class="diff-code diff-line-empty"></td>
                    <td class="diff-ln diff-line-added diff-split-divider">${row.newNum}</td>
                    <td class="diff-code diff-line-added"><span class="diff-sigil">+</span>${escapeHtml(row.newLine)}</td>
                </tr>`;
        }).join('');

        els.diffContainer.innerHTML = `
            <div class="diff-split-headers">
                <div>Original Source</div>
                <div>Optimized Source</div>
            </div>
            <div class="diff-scroll">
                <table class="diff-table diff-table-split">
                    <tbody>${bodyHtml}</tbody>
                </table>
            </div>
        `;
    }

    function renderUnifiedDiff(rows) {
        const linesHtml = [];
        for (const row of rows) {
            if (row.type === 'context') {
                linesHtml.push(`
                    <tr class="diff-row diff-side-context">
                        <td class="diff-ln">${row.oldNum}</td>
                        <td class="diff-ln">${row.newNum}</td>
                        <td class="diff-code"><span class="diff-sigil"> </span>${escapeHtml(row.oldLine)}</td>
                    </tr>`);
            } else if (row.type === 'modified') {
                linesHtml.push(`
                    <tr class="diff-row diff-line-removed">
                        <td class="diff-ln">${row.oldNum}</td>
                        <td class="diff-ln"></td>
                        <td class="diff-code"><span class="diff-sigil">-</span>${escapeHtml(row.oldLine)}</td>
                    </tr>
                    <tr class="diff-row diff-line-added">
                        <td class="diff-ln"></td>
                        <td class="diff-ln">${row.newNum}</td>
                        <td class="diff-code"><span class="diff-sigil">+</span>${escapeHtml(row.newLine)}</td>
                    </tr>`);
            } else if (row.type === 'removed') {
                linesHtml.push(`
                    <tr class="diff-row diff-line-removed">
                        <td class="diff-ln">${row.oldNum}</td>
                        <td class="diff-ln"></td>
                        <td class="diff-code"><span class="diff-sigil">-</span>${escapeHtml(row.oldLine)}</td>
                    </tr>`);
            } else {
                linesHtml.push(`
                    <tr class="diff-row diff-line-added">
                        <td class="diff-ln"></td>
                        <td class="diff-ln">${row.newNum}</td>
                        <td class="diff-code"><span class="diff-sigil">+</span>${escapeHtml(row.newLine)}</td>
                    </tr>`);
            }
        }

        els.diffContainer.innerHTML = `
            <div class="diff-scroll">
                <table class="diff-table">
                    <tbody>${linesHtml.join('')}</tbody>
                </table>
            </div>
        `;
    }

    function setDiffMode(mode) {
        diffMode = mode;
        for (const tabBtn of els.diffTabButtons) {
            tabBtn.classList.toggle('active', tabBtn.dataset.diffMode === mode);
        }
        renderDiffView();
    }

    function validateClientPayload(code, lang) {
        if (!code || !code.trim()) {
            return {
                title: 'Empty Source Code',
                message: 'Please write code before using Intent Mode.',
                allowRetry: false
            };
        }
        if (!lang) {
            return {
                title: 'No Language Selected',
                message: 'Select Java, C, C++, or Python before running Intent Mode.',
                allowRetry: false
            };
        }
        const key = (lang.key || '').toLowerCase();
        if (!SUPPORTED_KEYS.has(key)) {
            return {
                title: 'Unsupported Language',
                message: `Intent Mode supports Java, C, C++, and Python only. Currently selected language: ${lang.displayName}.`,
                allowRetry: false
            };
        }
        const sizeBytes = byteLength(code);
        if (sizeBytes > maxAiSourceBytes) {
            return {
                title: 'Source Code Too Large',
                message: `Source code (${sizeBytes} bytes) exceeds the Intent Mode limit of ${maxAiSourceBytes} bytes.`,
                allowRetry: false
            };
        }
        return null;
    }

    async function extractApiError(response) {
        try {
            const payload = await response.json();
            if (payload && payload.validationErrors && payload.validationErrors.code) {
                return payload.validationErrors.code;
            }
            if (payload && payload.message) {
                return payload.message;
            }
        } catch (ignored) {
            // Non-JSON error response
        }
        return `Intent Mode request failed with HTTP status ${response.status}.`;
    }

    function isValidResponseShape(data) {
        return Boolean(
            data
            && typeof data.isAlreadyOptimal === 'boolean'
            && typeof data.optimizedCode === 'string'
            && data.optimizedCode.trim().length > 0
            && !data.optimizedCode.includes('```')
            && data.originalComplexity
            && typeof data.originalComplexity.time === 'string'
            && data.originalComplexity.time.trim().length > 0
            && typeof data.originalComplexity.space === 'string'
            && data.originalComplexity.space.trim().length > 0
            && data.optimizedComplexity
            && typeof data.optimizedComplexity.time === 'string'
            && data.optimizedComplexity.time.trim().length > 0
            && typeof data.optimizedComplexity.space === 'string'
            && data.optimizedComplexity.space.trim().length > 0
            && Array.isArray(data.optimizationDetails)
            && data.optimizationDetails.length > 0
        );
    }

    async function startOptimization() {
        if (state === STATES.LOADING) {
            return;
        }

        const code = getCodeFn();
        const lang = getActiveLanguageFn();
        const validationError = validateClientPayload(code, lang);
        if (validationError) {
            setState(STATES.ERROR, {
                languageDisplay: lang ? lang.displayName : '--',
                title: validationError.title,
                message: validationError.message,
                allowRetry: validationError.allowRetry
            });
            return;
        }

        if (activeAbortController) {
            activeAbortController.abort();
            activeAbortController = null;
        }

        const myRequestId = ++activeRequestId;
        requestSnapshot = {
            requestId: myRequestId,
            code,
            languageKey: lang.key,
            languageDisplay: lang.displayName
        };
        lastResult = null;
        isDirtySinceSnapshot = false;

        if (window.innerWidth < 768) {
            diffMode = 'unified';
            for (const tabBtn of els.diffTabButtons) {
                tabBtn.classList.toggle('active', tabBtn.dataset.diffMode === diffMode);
            }
        }

        setState(STATES.LOADING, { languageDisplay: lang.displayName });

        const controller = new AbortController();
        activeAbortController = controller;
        const timeoutId = window.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);

        try {
            const response = await fetch('/api/ai/intent-optimize', {
                method: 'POST',
                headers: {
                    Accept: 'application/json',
                    'Content-Type': 'application/json'
                },
                body: JSON.stringify({
                    language: lang.key,
                    code
                }),
                signal: controller.signal
            });

            if (myRequestId !== activeRequestId || state === STATES.IDLE) {
                return;
            }

            if (!response.ok) {
                const msg = await extractApiError(response);
                setState(STATES.ERROR, {
                    languageDisplay: requestSnapshot.languageDisplay,
                    title: response.status === 422 ? 'Syntax / Validation Error' : 'Optimization Failed',
                    message: msg,
                    allowRetry: response.status !== 400 && response.status !== 413
                });
                return;
            }

            let data;
            try {
                data = await response.json();
            } catch (jsonErr) {
                setState(STATES.ERROR, {
                    languageDisplay: requestSnapshot.languageDisplay,
                    title: 'Invalid AI Response',
                    message: 'Received malformed JSON response from Intent Mode backend. Please click Retry.',
                    allowRetry: true
                });
                return;
            }

            if (myRequestId !== activeRequestId || state === STATES.IDLE) {
                return;
            }

            if (!isValidResponseShape(data)) {
                setState(STATES.ERROR, {
                    languageDisplay: requestSnapshot.languageDisplay,
                    title: 'Invalid AI Output',
                    message: 'AI response failed validation checks (missing complexity/details or contains Markdown fences). Please click Retry.',
                    allowRetry: true
                });
                return;
            }

            setState(STATES.SUCCESS, { result: data });
        } catch (err) {
            if (myRequestId !== activeRequestId || state === STATES.IDLE) {
                return;
            }
            const isTimeout = err && err.name === 'AbortError';
            setState(STATES.ERROR, {
                languageDisplay: requestSnapshot ? requestSnapshot.languageDisplay : '--',
                title: isTimeout ? 'AI Request Timed Out' : 'Network Error',
                message: isTimeout
                    ? 'AI optimization request timed out before finishing. Please try again.'
                    : (err && err.message ? `Network failure: ${err.message}` : 'Network error while contacting Intent Mode backend.'),
                allowRetry: true
            });
        } finally {
            window.clearTimeout(timeoutId);
            if (activeAbortController === controller) {
                activeAbortController = null;
            }
        }
    }

    function discardAndClose() {
        activeRequestId++;
        if (activeAbortController) {
            activeAbortController.abort();
            activeAbortController = null;
        }
        requestSnapshot = null;
        lastResult = null;
        isDirtySinceSnapshot = false;
        setState(STATES.IDLE);
    }

    function handleApplyClick() {
        if (!lastResult || lastResult.isAlreadyOptimal || !els.confirmBar) {
            return;
        }
        refreshStaleWarning();
        if (isDirtySinceSnapshot) {
            els.confirmMsg.textContent = 'Warning: Editor code or language changed since optimization ran. Overwrite current editor code anyway? (Undoable with Ctrl+Z)';
        } else {
            els.confirmMsg.textContent = 'Replace current editor code with the optimized version? You can undo in one step with Ctrl+Z.';
        }
        els.confirmBar.classList.remove('d-none');
    }

    function confirmApply() {
        if (!lastResult || !lastResult.optimizedCode) {
            return;
        }
        const applied = applyCodeFn(lastResult.optimizedCode);
        if (applied !== false) {
            showToastFn('Optimized code applied to editor. Press Ctrl+Z to undo.', 'success');
            discardAndClose();
        }
    }

    async function handleCopyOptimized() {
        if (!lastResult || !lastResult.optimizedCode) {
            return;
        }
        try {
            await navigator.clipboard.writeText(lastResult.optimizedCode);
            showToastFn('Optimized source code copied to clipboard.', 'success');
        } catch (err) {
            showToastFn('Failed to copy optimized code.', 'error');
        }
    }

    function wireEvents() {
        if (els.btn) {
            els.btn.addEventListener('click', startOptimization);
        }
        if (els.closeBtn) {
            els.closeBtn.addEventListener('click', discardAndClose);
        }
        if (els.discardBtn) {
            els.discardBtn.addEventListener('click', discardAndClose);
        }
        if (els.errorDiscardBtn) {
            els.errorDiscardBtn.addEventListener('click', discardAndClose);
        }
        if (els.retryBtn) {
            els.retryBtn.addEventListener('click', startOptimization);
        }
        if (els.applyBtn) {
            els.applyBtn.addEventListener('click', handleApplyClick);
        }
        if (els.confirmApplyBtn) {
            els.confirmApplyBtn.addEventListener('click', confirmApply);
        }
        if (els.cancelApplyBtn) {
            els.cancelApplyBtn.addEventListener('click', () => {
                if (els.confirmBar) {
                    els.confirmBar.classList.add('d-none');
                }
            });
        }
        if (els.copyBtn) {
            els.copyBtn.addEventListener('click', handleCopyOptimized);
        }
        if (els.backdrop) {
            els.backdrop.addEventListener('click', (event) => {
                if (event.target === els.backdrop) {
                    discardAndClose();
                }
            });
        }
        for (const tabBtn of els.diffTabButtons) {
            tabBtn.addEventListener('click', () => {
                setDiffMode(tabBtn.dataset.diffMode || 'split');
            });
        }
        document.addEventListener('keydown', (event) => {
            if (event.key === 'Escape' && state !== STATES.IDLE) {
                event.preventDefault();
                discardAndClose();
            }
        });
    }

    function init(options = {}) {
        getCodeFn = options.getCode || (() => '');
        getActiveLanguageFn = options.getActiveLanguage || (() => null);
        applyCodeFn = options.applyCode || (() => false);
        showToastFn = options.showToast || (() => {});
        maxAiSourceBytes = Number(options.maxAiSourceBytes) || 32768;

        cacheElements();
        wireEvents();
        updateToolbarButton();
    }

    function onEditorCodeChange() {
        updateToolbarButton();
        refreshStaleWarning();
    }

    function onLanguageChange() {
        updateToolbarButton();
        refreshStaleWarning();
    }

    function getState() {
        return state;
    }

    return {
        init,
        startOptimization,
        discardAndClose,
        onEditorCodeChange,
        onLanguageChange,
        getState,
        computeLineDiff
    };
})();
