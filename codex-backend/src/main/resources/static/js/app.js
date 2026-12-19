/**
 * Main UI controller for CodeX With kartik IDE.
 */
(() => {
    const STORAGE_KEYS = {
        theme: 'codex.ui.theme.v2',
        editorTheme: 'codex.editor.theme.v2',
        fontSize: 'codex.editor.fontSize'
    };

    const appRoot = document.getElementById('codex-app');
    const pollingIntervalMs = Number(appRoot?.dataset.pollingInterval || 750);
    const pollingMaxDurationMs = Number(appRoot?.dataset.pollingMaxDuration || 25000);
    const maxSourceBytes = Number(appRoot?.dataset.maxSourceBytes || 65536);
    const maxStdinBytes = Number(appRoot?.dataset.maxStdinBytes || 16384);
    const maxAiSourceBytes = Number(appRoot?.dataset.maxAiSourceBytes || 32768);

    // Elements
    const languageSelect = document.getElementById('language-select');
    const langPaletteBtn = document.getElementById('lang-palette-btn');
    const langPaletteBackdrop = document.getElementById('lang-palette-backdrop');
    const langPaletteInput = document.getElementById('lang-palette-input');
    const langPaletteList = document.getElementById('lang-palette-list');
    const languageVersionBadge = document.getElementById('language-version-badge');
    const activeFileTab = document.getElementById('active-file-tab');
    const editorDirtyDot = document.getElementById('editor-dirty-dot');
    const sourceSizeCounter = document.getElementById('source-size-counter');
    const footerLanguageInfo = document.getElementById('footer-language-info');
    const cursorPositionEl = document.getElementById('cursor-position');

    const engineStatusBadge = document.getElementById('engine-status-badge');
    const engineStatusDot = document.getElementById('engine-status-dot');
    const engineStatusText = document.getElementById('engine-status-text');

    const fontDecreaseBtn = document.getElementById('font-decrease-btn');
    const fontIncreaseBtn = document.getElementById('font-increase-btn');
    const fontSizeDisplay = document.getElementById('font-size-display');
    const editorThemeSelect = document.getElementById('editor-theme-select');
    const themeToggleBtn = document.getElementById('theme-toggle-btn');
    const themeToggleLabel = document.getElementById('theme-toggle-label');
    const themeIconSun = document.getElementById('theme-icon-sun');
    const themeIconMoon = document.getElementById('theme-icon-moon');

    const resetCodeBtn = document.getElementById('reset-code-btn');
    const navClearOutputBtn = document.getElementById('nav-clear-output-btn');
    const findReplaceBtn = document.getElementById('find-replace-btn');
    const copyCodeBtn = document.getElementById('copy-code-btn');
    const fullscreenEditorBtn = document.getElementById('fullscreen-editor-btn');
    const fullscreenIconEnter = document.getElementById('fullscreen-icon-enter');
    const fullscreenIconExit = document.getElementById('fullscreen-icon-exit');
    const editorCard = document.getElementById('editor-card');

    const runCodeBtn = document.getElementById('run-code-btn');
    const runBtnIdle = document.getElementById('run-btn-idle');
    const runBtnLoading = document.getElementById('run-btn-loading');
    const stopExecutionBtn = document.getElementById('stop-execution-btn');

    const stdinInput = document.getElementById('stdin-input');
    const stdinCounter = document.getElementById('stdin-counter');
    const sampleStdinBtn = document.getElementById('sample-stdin-btn');
    const clearStdinBtn = document.getElementById('clear-stdin-btn');

    const copyOutputBtn = document.getElementById('copy-output-btn');
    const clearOutputBtn = document.getElementById('clear-output-btn');
    const executionStatusBadge = document.getElementById('execution-status-badge');
    const metricTime = document.getElementById('metric-time');
    const metricMemory = document.getElementById('metric-memory');
    const metricRoundtrip = document.getElementById('metric-roundtrip');

    const outputLoadingBanner = document.getElementById('output-loading-banner');
    const loadingStatusTitle = document.getElementById('loading-status-title');
    const loadingStatusSubtitle = document.getElementById('loading-status-subtitle');
    const diagnosticBanner = document.getElementById('diagnostic-banner');
    const diagnosticTitleText = document.getElementById('diagnostic-title-text');
    const diagnosticMessageText = document.getElementById('diagnostic-message-text');
    const retryEngineBtn = document.getElementById('retry-engine-btn');
    const outputEmptyState = document.getElementById('output-empty-state');

    const compileOutputSection = document.getElementById('compile-output-section');
    const compileOutputPre = document.getElementById('compile-output-pre');
    const stdoutSection = document.getElementById('stdout-section');
    const stdoutPre = document.getElementById('stdout-pre');
    const stderrSection = document.getElementById('stderr-section');
    const stderrPre = document.getElementById('stderr-pre');
    const outputTruncatedNote = document.getElementById('output-truncated-note');

    const textEncoder = new TextEncoder();

    let languagesCatalog = [];
    let activeLanguage = null;
    let isLoadingEngine = false;
    let uiTheme = 'dark';
    let editorTheme = 'codex-obsidian';
    let fontSize = 14;
    let isFullscreen = false;
    let paletteActiveIndex = 0;
    let paletteFilteredLanguages = [];

    function readStorage(key, fallback) {
        try {
            return window.localStorage.getItem(key) || fallback;
        } catch (ignored) {
            return fallback;
        }
    }

    function writeStorage(key, value) {
        try {
            window.localStorage.setItem(key, value);
        } catch (ignored) {
            // Ignore storage restrictions
        }
    }

    function byteLength(text) {
        return textEncoder.encode(text || '').length;
    }

    function formatBytes(bytes) {
        if (bytes < 1024) {
            return `${bytes} B`;
        }
        return `${(bytes / 1024).toFixed(1)} KB`;
    }

    function showToast(message, variant = 'info') {
        const container = document.getElementById('toast-container');
        if (!container || !window.bootstrap) {
            return;
        }
        const wrapper = document.createElement('div');
        const bgClass = variant === 'error'
            ? 'text-bg-danger'
            : variant === 'success'
                ? 'text-bg-success'
                : 'text-bg-dark';

        wrapper.className = `toast align-items-center ${bgClass} border-0`;
        wrapper.setAttribute('role', 'status');
        wrapper.innerHTML = `
            <div class="d-flex">
                <div class="toast-body small"></div>
                <button type="button" class="btn-close btn-close-white me-2 m-auto" data-bs-dismiss="toast" aria-label="Close"></button>
            </div>
        `;
        wrapper.querySelector('.toast-body').textContent = message;
        container.appendChild(wrapper);

        const toast = new window.bootstrap.Toast(wrapper, { delay: 2400 });
        wrapper.addEventListener('hidden.bs.toast', () => wrapper.remove());
        toast.show();
    }

    function applyUiTheme(nextTheme) {
        uiTheme = nextTheme === 'light' ? 'light' : 'dark';
        document.documentElement.setAttribute('data-theme', uiTheme);
        writeStorage(STORAGE_KEYS.theme, uiTheme);

        if (uiTheme === 'light') {
            themeIconSun.classList.remove('d-none');
            themeIconMoon.classList.add('d-none');
            themeToggleLabel.textContent = 'Light';
        } else {
            themeIconSun.classList.add('d-none');
            themeIconMoon.classList.remove('d-none');
            themeToggleLabel.textContent = 'Dark';
        }
    }

    function applyEditorTheme(nextEditorTheme) {
        editorTheme = nextEditorTheme || 'codex-obsidian';
        if (editorThemeSelect) {
            editorThemeSelect.value = editorTheme;
        }
        writeStorage(STORAGE_KEYS.editorTheme, editorTheme);
        window.CodeXEditor.setTheme(editorTheme);
    }

    function applyFontSize(nextSize) {
        fontSize = window.CodeXEditor.setFontSize(nextSize);
        fontSizeDisplay.textContent = `${fontSize}px`;
        writeStorage(STORAGE_KEYS.fontSize, String(fontSize));
    }

    function updateEditorMeta(code) {
        const bytes = byteLength(code);
        sourceSizeCounter.textContent = formatBytes(bytes);
        sourceSizeCounter.classList.toggle('text-danger', bytes > maxSourceBytes);

        if (activeLanguage) {
            editorDirtyDot.classList.toggle('d-none', !window.CodeXEditor.isModifiedFromStarter(activeLanguage));
        } else {
            editorDirtyDot.classList.add('d-none');
        }
        if (window.CodeXIntentMode) {
            window.CodeXIntentMode.onEditorCodeChange(code);
        }
        if (window.CodeXExplainCode) {
            window.CodeXExplainCode.onEditorChange(code);
        }
    }

    function updateStdinCounter() {
        const bytes = byteLength(stdinInput.value);
        stdinCounter.textContent = `${bytes} / ${maxStdinBytes} B`;
        stdinCounter.classList.toggle('text-danger', bytes > maxStdinBytes);
    }

    function setEngineBadge(state, text) {
        engineStatusDot.className = 'status-dot';
        if (state === 'online') {
            engineStatusDot.classList.add('dot-online');
        } else if (state === 'offline') {
            engineStatusDot.classList.add('dot-offline');
        } else {
            engineStatusDot.classList.add('dot-checking');
        }
        engineStatusText.textContent = text;
    }

    function setStatusBadge(statusLabel) {
        const normalized = (statusLabel || 'Idle').toLowerCase();
        executionStatusBadge.className = 'execution-badge';

        if (normalized === 'accepted') {
            executionStatusBadge.classList.add('badge-accepted');
            executionStatusBadge.textContent = '✓ Accepted';
            return;
        } else if (normalized === 'processing') {
            executionStatusBadge.classList.add('badge-processing');
        } else if (normalized === 'compilation error') {
            executionStatusBadge.classList.add('badge-compile-error');
        } else if (normalized === 'time limit exceeded') {
            executionStatusBadge.classList.add('badge-tle');
        } else if (normalized === 'runtime error') {
            executionStatusBadge.classList.add('badge-runtime-error');
        } else if (normalized === 'internal execution error') {
            executionStatusBadge.classList.add('badge-internal-error');
        } else if (normalized === 'validation error') {
            executionStatusBadge.classList.add('badge-validation-error');
        } else {
            executionStatusBadge.classList.add('badge-idle');
        }

        executionStatusBadge.textContent = statusLabel || 'Idle';
    }

    function formatMemory(memoryKb) {
        if (memoryKb == null) {
            return '--';
        }
        if (memoryKb >= 1024) {
            return `${(memoryKb / 1024).toFixed(1)} MB`;
        }
        return `${memoryKb} KB`;
    }

    function updateMetrics({ time, memory, roundtrip }) {
        metricTime.textContent = time != null && time !== '' ? `${time}s` : '--';
        metricMemory.textContent = formatMemory(memory);
        metricMemory.title = memory != null ? `${memory} KB` : 'Peak memory usage reported by Judge0';
        metricRoundtrip.textContent = roundtrip != null ? `${roundtrip}ms` : '--';
    }

    function clearOutput() {
        setStatusBadge('Idle');
        updateMetrics({ time: null, memory: null, roundtrip: null });
        outputLoadingBanner.classList.add('d-none');
        diagnosticBanner.classList.add('d-none');
        compileOutputSection.classList.add('d-none');
        stdoutSection.classList.add('d-none');
        stderrSection.classList.add('d-none');
        outputTruncatedNote.classList.add('d-none');
        compileOutputPre.textContent = '';
        stdoutPre.textContent = '';
        stderrPre.textContent = '';
        outputEmptyState.classList.remove('d-none');
    }

    function showDiagnostic(title, message, showRetry = false) {
        outputEmptyState.classList.add('d-none');
        outputLoadingBanner.classList.add('d-none');
        diagnosticBanner.classList.remove('d-none');
        diagnosticTitleText.textContent = title;
        diagnosticMessageText.textContent = message;
        retryEngineBtn.classList.toggle('d-none', !showRetry);
    }

    function setExecutingState(executing) {
        runCodeBtn.disabled = executing || !activeLanguage;
        languageSelect.disabled = executing || languagesCatalog.length === 0;
        runBtnIdle.classList.toggle('d-none', executing);
        runBtnLoading.classList.toggle('d-none', !executing);
        stopExecutionBtn.classList.toggle('d-none', !executing);
    }

    function selectLanguageById(languageId) {
        const found = languagesCatalog.find((item) => String(item.id) === String(languageId));
        if (!found) {
            return;
        }
        activeLanguage = found;
        languageSelect.value = String(found.id);
        languageVersionBadge.textContent = found.name;
        const baseName = found.key === 'java' ? 'Main' : 'main';
        activeFileTab.textContent = `${baseName}.${found.fileExtension}`;
        footerLanguageInfo.textContent = `${found.name} (Judge0 ID ${found.id})`;
        window.CodeXEditor.switchLanguage(found);
        runCodeBtn.disabled = window.CodeXCompiler.isBusy();
        updateEditorMeta(window.CodeXEditor.getCode());
        if (window.CodeXIntentMode) {
            window.CodeXIntentMode.onLanguageChange(found);
        }
        if (window.CodeXExplainCode) {
            window.CodeXExplainCode.onLanguageChange(found);
        }
    }

    async function loadEngineAndLanguages(forceRefresh = false) {
        if (isLoadingEngine) {
            return;
        }
        isLoadingEngine = true;
        setEngineBadge('checking', 'Checking engine...');
        engineStatusBadge.title = 'Checking Judge0 connection...';

        if (languagesCatalog.length === 0) {
            languageSelect.innerHTML = '<option value="">Loading languages...</option>';
            languageSelect.disabled = true;
            languageVersionBadge.textContent = 'Loading...';
            runCodeBtn.disabled = true;
        }
        if (retryEngineBtn) {
            retryEngineBtn.disabled = true;
        }

        try {
            const [healthOutcome, languagesOutcome] = await Promise.allSettled([
                window.CodeXCompiler.fetchHealth(),
                window.CodeXCompiler.fetchLanguages(forceRefresh)
            ]);

            if (healthOutcome.status === 'fulfilled') {
                const h = healthOutcome.value;
                engineStatusBadge.title = h.judge0Detail || 'Judge0 engine status';
                if (h.judge0 === 'UP') {
                    const modeSuffix = h.engineMode === 'FALLBACK' ? ' · Cloud CE' : '';
                    setEngineBadge('online', `Judge0 Online (${h.judge0ResponseTimeMs}ms)${modeSuffix}`);
                } else {
                    setEngineBadge('offline', 'Judge0 Offline');
                }
            } else {
                engineStatusBadge.title = 'Unable to reach backend /api/health';
                setEngineBadge('offline', 'Backend Unreachable');
            }

            if (languagesOutcome.status === 'fulfilled') {
                const languages = languagesOutcome.value;
                languagesCatalog = Array.isArray(languages) ? languages : [];
                languageSelect.innerHTML = '';

                if (languagesCatalog.length === 0) {
                    const option = document.createElement('option');
                    option.value = '';
                    option.textContent = 'Unavailable — No languages';
                    languageSelect.appendChild(option);
                    languageSelect.disabled = true;
                    languageVersionBadge.textContent = 'Unavailable';
                    runCodeBtn.disabled = true;
                    showDiagnostic('No Languages Available', 'Judge0 did not advertise any supported languages.', true);
                    return;
                }

                for (const lang of languagesCatalog) {
                    const option = document.createElement('option');
                    option.value = String(lang.id);
                    option.textContent = `${lang.displayName} — ${lang.name} (#${lang.id})`;
                    languageSelect.appendChild(option);
                }

                languageSelect.disabled = false;
                const preferred = activeLanguage
                    ? languagesCatalog.find((l) => l.key === activeLanguage.key) || languagesCatalog[0]
                    : languagesCatalog.find((l) => l.key === 'python') || languagesCatalog[0];

                const hadDiagnostic = !diagnosticBanner.classList.contains('d-none');
                diagnosticBanner.classList.add('d-none');
                if (hadDiagnostic && !stdoutPre.textContent && !stderrPre.textContent && !compileOutputPre.textContent) {
                    outputEmptyState.classList.remove('d-none');
                }
                selectLanguageById(preferred.id);
                if (forceRefresh) {
                    showToast(`Connected to Judge0 (${languagesCatalog.length} languages loaded).`, 'success');
                }
            } else {
                languagesCatalog = [];
                activeLanguage = null;
                languageSelect.innerHTML = '<option value="">Unavailable</option>';
                languageSelect.disabled = true;
                languageVersionBadge.textContent = 'Unavailable';
                footerLanguageInfo.textContent = 'Language: Unavailable';
                runCodeBtn.disabled = true;

                const reason = languagesOutcome.reason?.message || 'Unable to connect to Judge0 execution engine.';
                showDiagnostic(
                    'Judge0 Execution Engine Unavailable',
                    `${reason}\nStart local Judge0 in judge0-local/ via Docker Compose (port 2358) or verify internet access to Judge0 CE, then click Retry Connection.`,
                    true
                );
            }
        } finally {
            isLoadingEngine = false;
            if (retryEngineBtn) {
                retryEngineBtn.disabled = false;
            }
        }
    }

    function renderExecutionResult(result) {
        outputEmptyState.classList.add('d-none');
        outputLoadingBanner.classList.add('d-none');
        diagnosticBanner.classList.add('d-none');

        setStatusBadge(result.status || 'Internal Execution Error');
        updateMetrics({
            time: result.time,
            memory: result.memory,
            roundtrip: result.judge0ResponseTimeMs
        });

        let hasAnyStream = false;

        if (result.compile_output) {
            compileOutputPre.textContent = result.compile_output;
            compileOutputSection.classList.remove('d-none');
            hasAnyStream = true;
        } else {
            compileOutputSection.classList.add('d-none');
        }

        if (result.stdout) {
            stdoutPre.textContent = result.stdout;
            stdoutSection.classList.remove('d-none');
            hasAnyStream = true;
        } else {
            stdoutSection.classList.add('d-none');
        }

        if (result.stderr) {
            stderrPre.textContent = result.stderr;
            stderrSection.classList.remove('d-none');
            hasAnyStream = true;
        } else {
            stderrSection.classList.add('d-none');
        }

        if (!hasAnyStream) {
            stdoutPre.textContent = '(Program exited with no output)';
            stdoutSection.classList.remove('d-none');
        }

        outputTruncatedNote.classList.toggle('d-none', !result.truncated);
    }

    function handleRunCode() {
        if (window.CodeXCompiler.isBusy()) {
            return;
        }
        if (!activeLanguage) {
            showToast('Select a language after connecting to Judge0.', 'error');
            return;
        }

        const sourceCode = window.CodeXEditor.getCode();
        if (!sourceCode || !sourceCode.trim()) {
            clearOutput();
            setStatusBadge('Validation Error');
            showDiagnostic('Validation Error', 'Source code cannot be empty. Write a program before running.');
            return;
        }

        const sourceBytes = byteLength(sourceCode);
        if (sourceBytes > maxSourceBytes) {
            clearOutput();
            setStatusBadge('Validation Error');
            showDiagnostic('Source Size Limit Exceeded', `Source code (${sourceBytes} bytes) exceeds limit of ${maxSourceBytes} bytes.`);
            return;
        }

        const stdin = stdinInput.value || '';
        const stdinBytes = byteLength(stdin);
        if (stdinBytes > maxStdinBytes) {
            clearOutput();
            setStatusBadge('Validation Error');
            showDiagnostic('Input Size Limit Exceeded', `Standard input (${stdinBytes} bytes) exceeds limit of ${maxStdinBytes} bytes.`);
            return;
        }

        clearOutput();
        outputEmptyState.classList.add('d-none');
        outputLoadingBanner.classList.remove('d-none');
        loadingStatusTitle.textContent = `Submitting ${activeLanguage.displayName} program...`;
        loadingStatusSubtitle.textContent = 'Sending code securely to Judge0 sandbox';
        setStatusBadge('Processing');
        setExecutingState(true);

        try {
            window.CodeXCompiler.executeCode({
                languageId: activeLanguage.id,
                sourceCode,
                stdin,
                pollIntervalMs: pollingIntervalMs,
                maxPollDurationMs: pollingMaxDurationMs,
                onSubmitted(submission) {
                    loadingStatusTitle.textContent = `${submission.languageName} — ${submission.statusDescription || 'In Queue'}`;
                    loadingStatusSubtitle.textContent = `Token: ${submission.token} (polling for output)`;
                },
                onPollingUpdate(result) {
                    setStatusBadge(result.status || 'Processing');
                    loadingStatusTitle.textContent = `${activeLanguage.displayName} — ${result.statusDescription || 'Processing'}`;
                    updateMetrics({
                        time: result.time,
                        memory: result.memory,
                        roundtrip: result.judge0ResponseTimeMs
                    });
                },
                onComplete(result) {
                    setExecutingState(false);
                    renderExecutionResult(result);
                },
                onError(message) {
                    setExecutingState(false);
                    setStatusBadge('Internal Execution Error');
                    showDiagnostic('Execution Error', message, true);
                },
                onCancelled() {
                    setExecutingState(false);
                    outputLoadingBanner.classList.add('d-none');
                    setStatusBadge('Idle');
                    showDiagnostic('Execution Stopped', 'Result polling stopped by user.');
                }
            });
        } catch (err) {
            setExecutingState(false);
            setStatusBadge('Internal Execution Error');
            showDiagnostic('Execution Error', err && err.message ? err.message : 'Failed to initiate code execution.', true);
        }
    }

    function toggleFullscreen(forceState) {
        isFullscreen = typeof forceState === 'boolean' ? forceState : !isFullscreen;
        editorCard.classList.toggle('editor-fullscreen', isFullscreen);
        fullscreenIconEnter.classList.toggle('d-none', isFullscreen);
        fullscreenIconExit.classList.toggle('d-none', !isFullscreen);
        window.requestAnimationFrame(() => window.CodeXEditor.layout());
    }

    async function copyToClipboard(text, label) {
        if (!text) {
            showToast(`Nothing to copy from ${label}.`);
            return;
        }
        try {
            await navigator.clipboard.writeText(text);
            showToast(`${label} copied to clipboard.`, 'success');
        } catch (err) {
            showToast(`Failed to copy ${label}.`, 'error');
        }
    }

    function setupSplitResizers() {
        const workspace = document.getElementById('ide-workspace');
        const editorPane = document.getElementById('editor-pane');
        const workspaceResizer = document.getElementById('workspace-resizer');

        const ioPane = document.getElementById('io-pane');
        const ioTopPane = document.getElementById('io-top-pane');
        const ioResizer = document.getElementById('io-resizer');

        if (workspace && editorPane && workspaceResizer) {
            let draggingH = false;
            workspaceResizer.addEventListener('pointerdown', (event) => {
                draggingH = true;
                workspaceResizer.classList.add('active');
                document.body.classList.add('resizing');
                workspaceResizer.setPointerCapture(event.pointerId);
            });

            workspaceResizer.addEventListener('pointermove', (event) => {
                if (!draggingH) {
                    return;
                }
                const rect = workspace.getBoundingClientRect();
                const minWidth = 280;
                const maxWidth = rect.width - 280;
                const nextWidth = Math.max(minWidth, Math.min(maxWidth, event.clientX - rect.left));
                const percent = (nextWidth / rect.width) * 100;
                editorPane.style.flex = `0 0 ${percent.toFixed(2)}%`;
                window.requestAnimationFrame(() => window.CodeXEditor.layout());
            });

            const stopH = () => {
                if (!draggingH) {
                    return;
                }
                draggingH = false;
                workspaceResizer.classList.remove('active');
                document.body.classList.remove('resizing');
                window.CodeXEditor.layout();
            };

            workspaceResizer.addEventListener('pointerup', stopH);
            workspaceResizer.addEventListener('pointercancel', stopH);
        }

        if (ioPane && ioTopPane && ioResizer) {
            let draggingV = false;
            ioResizer.addEventListener('pointerdown', (event) => {
                draggingV = true;
                ioResizer.classList.add('active');
                document.body.classList.add('resizing');
                ioResizer.setPointerCapture(event.pointerId);
            });

            ioResizer.addEventListener('pointermove', (event) => {
                if (!draggingV) {
                    return;
                }
                const rect = ioPane.getBoundingClientRect();
                const minH = 120;
                const maxH = rect.height - 200;
                const nextH = Math.max(minH, Math.min(maxH, event.clientY - rect.top));
                const percent = (nextH / rect.height) * 100;
                ioTopPane.style.flex = `0 0 ${percent.toFixed(2)}%`;
            });

            const stopV = () => {
                if (!draggingV) {
                    return;
                }
                draggingV = false;
                ioResizer.classList.remove('active');
                document.body.classList.remove('resizing');
            };

            ioResizer.addEventListener('pointerup', stopV);
            ioResizer.addEventListener('pointercancel', stopV);
        }
    }

    function wireEvents() {
        languageSelect.addEventListener('change', (event) => {
            selectLanguageById(event.target.value);
        });

        runCodeBtn.addEventListener('click', handleRunCode);

        stopExecutionBtn.addEventListener('click', () => {
            window.CodeXCompiler.stopExecution(() => {
                setExecutingState(false);
                outputLoadingBanner.classList.add('d-none');
                setStatusBadge('Idle');
                showDiagnostic('Execution Stopped', 'Polling stopped by user.');
            });
        });

        resetCodeBtn.addEventListener('click', () => {
            if (!activeLanguage) {
                return;
            }
            if (window.CodeXEditor.isModifiedFromStarter(activeLanguage)) {
                const confirmed = window.confirm(
                    `Reset ${activeLanguage.displayName} code back to its starter template? Your unsaved edits will be replaced.`
                );
                if (!confirmed) {
                    return;
                }
            }
            window.CodeXEditor.resetToStarter(activeLanguage);
            showToast(`Reset ${activeLanguage.displayName} to starter template.`, 'success');
        });

        clearOutputBtn.addEventListener('click', clearOutput);
        navClearOutputBtn.addEventListener('click', clearOutput);

        copyCodeBtn.addEventListener('click', () => {
            copyToClipboard(window.CodeXEditor.getCode(), 'Source code');
        });

        copyOutputBtn.addEventListener('click', () => {
            const parts = [];
            if (!compileOutputSection.classList.contains('d-none') && compileOutputPre.textContent) {
                parts.push(`[Compilation Output]\n${compileOutputPre.textContent}`);
            }
            if (!stdoutSection.classList.contains('d-none') && stdoutPre.textContent) {
                parts.push(`[Standard Output]\n${stdoutPre.textContent}`);
            }
            if (!stderrSection.classList.contains('d-none') && stderrPre.textContent) {
                parts.push(`[Standard Error]\n${stderrPre.textContent}`);
            }
            copyToClipboard(parts.join('\n\n'), 'Terminal output');
        });

        findReplaceBtn.addEventListener('click', () => window.CodeXEditor.triggerFindAndReplace());
        fullscreenEditorBtn.addEventListener('click', () => toggleFullscreen());

        fontDecreaseBtn.addEventListener('click', () => applyFontSize(fontSize - 1));
        fontIncreaseBtn.addEventListener('click', () => applyFontSize(fontSize + 1));

        editorThemeSelect.addEventListener('change', (event) => {
            applyEditorTheme(event.target.value);
        });

        themeToggleBtn.addEventListener('click', () => {
            const nextUi = uiTheme === 'dark' ? 'light' : 'dark';
            applyUiTheme(nextUi);
            if (editorTheme !== 'hc-black') {
                applyEditorTheme(nextUi === 'light' ? 'vs' : 'codex-obsidian');
            }
        });

        stdinInput.addEventListener('input', updateStdinCounter);
        sampleStdinBtn.addEventListener('click', () => {
            stdinInput.value = '10\n20';
            updateStdinCounter();
        });
        clearStdinBtn.addEventListener('click', () => {
            stdinInput.value = '';
            updateStdinCounter();
        });

        engineStatusBadge.addEventListener('click', () => loadEngineAndLanguages(true));
        engineStatusBadge.addEventListener('keydown', (event) => {
            if (event.key === 'Enter' || event.key === ' ') {
                event.preventDefault();
                loadEngineAndLanguages(true);
            }
        });
        retryEngineBtn.addEventListener('click', () => loadEngineAndLanguages(true));

        if (langPaletteBtn) {
            langPaletteBtn.addEventListener('click', () => openLanguagePalette());
        }
        if (langPaletteBackdrop) {
            langPaletteBackdrop.addEventListener('click', (event) => {
                if (event.target === langPaletteBackdrop) {
                    closeLanguagePalette();
                }
            });
        }
        if (langPaletteInput) {
            langPaletteInput.addEventListener('input', () => {
                paletteActiveIndex = 0;
                renderLanguagePalette(langPaletteInput.value);
            });
            langPaletteInput.addEventListener('keydown', (event) => {
                if (event.key === 'ArrowDown') {
                    event.preventDefault();
                    if (paletteFilteredLanguages.length > 0) {
                        paletteActiveIndex = (paletteActiveIndex + 1) % paletteFilteredLanguages.length;
                        renderLanguagePalette(langPaletteInput.value);
                    }
                } else if (event.key === 'ArrowUp') {
                    event.preventDefault();
                    if (paletteFilteredLanguages.length > 0) {
                        paletteActiveIndex = (paletteActiveIndex - 1 + paletteFilteredLanguages.length) % paletteFilteredLanguages.length;
                        renderLanguagePalette(langPaletteInput.value);
                    }
                } else if (event.key === 'Enter') {
                    event.preventDefault();
                    const chosen = paletteFilteredLanguages[paletteActiveIndex];
                    if (chosen) {
                        selectLanguageById(chosen.id);
                        closeLanguagePalette();
                        window.CodeXEditor.focus();
                    }
                } else if (event.key === 'Escape') {
                    event.preventDefault();
                    closeLanguagePalette();
                }
            });
        }

        document.addEventListener('keydown', (event) => {
            if ((event.ctrlKey || event.metaKey) && event.key === 'Enter') {
                event.preventDefault();
                handleRunCode();
            } else if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
                event.preventDefault();
                openLanguagePalette();
            } else if (event.key === 'F11') {
                event.preventDefault();
                toggleFullscreen();
            } else if (event.key === 'Escape') {
                if (langPaletteBackdrop && !langPaletteBackdrop.classList.contains('d-none')) {
                    closeLanguagePalette();
                } else if (isFullscreen) {
                    toggleFullscreen(false);
                }
            }
        });
    }

    function openLanguagePalette() {
        if (!langPaletteBackdrop || languagesCatalog.length === 0) {
            return;
        }
        paletteActiveIndex = Math.max(0, languagesCatalog.findIndex((l) => activeLanguage && l.id === activeLanguage.id));
        langPaletteBackdrop.classList.remove('d-none');
        langPaletteInput.value = '';
        renderLanguagePalette('');
        window.requestAnimationFrame(() => langPaletteInput.focus());
    }

    function closeLanguagePalette() {
        if (langPaletteBackdrop) {
            langPaletteBackdrop.classList.add('d-none');
        }
    }

    function renderLanguagePalette(query) {
        if (!langPaletteList) {
            return;
        }
        const term = (query || '').trim().toLowerCase();
        paletteFilteredLanguages = languagesCatalog.filter((lang) => {
            if (!term) {
                return true;
            }
            return lang.displayName.toLowerCase().includes(term)
                || lang.name.toLowerCase().includes(term)
                || lang.key.toLowerCase().includes(term)
                || String(lang.id).includes(term);
        });

        if (paletteActiveIndex >= paletteFilteredLanguages.length) {
            paletteActiveIndex = 0;
        }

        langPaletteList.innerHTML = '';
        if (paletteFilteredLanguages.length === 0) {
            const empty = document.createElement('div');
            empty.className = 'p-3 text-center small text-muted-custom';
            empty.textContent = 'No matching languages found.';
            langPaletteList.appendChild(empty);
            return;
        }

        paletteFilteredLanguages.forEach((lang, index) => {
            const btn = document.createElement('button');
            btn.type = 'button';
            btn.className = 'lang-palette-item';
            if (index === paletteActiveIndex) {
                btn.classList.add('active');
            }
            if (activeLanguage && lang.id === activeLanguage.id) {
                btn.classList.add('selected');
            }
            const labelSpan = document.createElement('span');
            labelSpan.textContent = `${lang.displayName} — ${lang.name}`;
            const metaSpan = document.createElement('span');
            metaSpan.className = 'lang-palette-meta';
            metaSpan.textContent = `.${lang.fileExtension} · #${lang.id}`;
            btn.appendChild(labelSpan);
            btn.appendChild(metaSpan);
            btn.addEventListener('click', () => {
                selectLanguageById(lang.id);
                closeLanguagePalette();
                window.CodeXEditor.focus();
            });
            langPaletteList.appendChild(btn);
        });
    }

    function bootstrap() {
        if (window.lucide) {
            window.lucide.createIcons();
        }

        const savedUiTheme = readStorage(STORAGE_KEYS.theme, 'dark');
        const savedEditorTheme = readStorage(
            STORAGE_KEYS.editorTheme,
            savedUiTheme === 'light' ? 'vs' : 'codex-obsidian'
        );
        const savedFontSize = Number(readStorage(STORAGE_KEYS.fontSize, '14')) || 14;

        applyUiTheme(savedUiTheme);
        editorTheme = savedEditorTheme;
        if (editorThemeSelect) {
            editorThemeSelect.value = savedEditorTheme;
        }
        fontSize = savedFontSize;
        fontSizeDisplay.textContent = `${fontSize}px`;

        window.CodeXEditor.init({
            initialTheme: savedEditorTheme,
            initialFontSize: savedFontSize,
            onChange: updateEditorMeta,
            onCursorChange: (line, col) => {
                cursorPositionEl.textContent = `Ln ${line}, Col ${col}`;
            },
            onRunShortcut: handleRunCode,
            onLangPaletteShortcut: openLanguagePalette
        });

        updateStdinCounter();
        setupSplitResizers();
        if (window.CodeXIntentMode) {
            window.CodeXIntentMode.init({
                getCode: () => window.CodeXEditor.getCode(),
                getActiveLanguage: () => activeLanguage,
                applyCode: (nextCode) => window.CodeXEditor.applyCodePreservingUndo(nextCode),
                showToast,
                maxAiSourceBytes
            });
        }
        if (window.CodeXExplainCode) {
            window.CodeXExplainCode.init({
                getCode: () => window.CodeXEditor.getCode(),
                getActiveLanguage: () => activeLanguage,
                showToast
            });
        }
        wireEvents();
        loadEngineAndLanguages(false);
    }

    document.addEventListener('DOMContentLoaded', bootstrap);
})();
