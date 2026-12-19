/**
 * CodeXEditor — Monaco Editor wrapper with lazy AMD initialization,
 * per-language draft preservation, cursor tracking, theme & font controls,
 * and automatic textarea fallback if offline CDN blocks Monaco assets.
 */
window.CodeXEditor = (() => {
    const MONACO_CDN_BASE = 'https://cdn.jsdelivr.net/npm/monaco-editor@0.52.2/min/vs';

    let monacoEditor = null;
    let monacoLoaded = false;
    let fallbackMode = false;
    let fallbackWired = false;
    let monacoInitTimer = null;

    let currentLanguage = null;
    let currentCode = '';
    let currentTheme = 'codex-obsidian';
    let currentFontSize = 14;

    const draftsByKey = new Map();
    const fallbackUndoStack = [];
    let onChangeCallback = null;
    let onCursorCallback = null;
    let onRunShortcutCallback = null;
    let onLangPaletteShortcutCallback = null;

    function normalizeLineEndings(text) {
        return (text || '').replace(/\r\n/g, '\n');
    }

    function getFallbackElement() {
        return document.getElementById('fallback-editor');
    }

    function hideLoadingOverlay() {
        const overlay = document.getElementById('monaco-loading-overlay');
        if (overlay) {
            overlay.classList.add('d-none');
        }
    }

    function activateFallbackEditor() {
        if (monacoLoaded) {
            return;
        }
        if (monacoInitTimer !== null) {
            window.clearTimeout(monacoInitTimer);
            monacoInitTimer = null;
        }
        fallbackMode = true;
        hideLoadingOverlay();
        const monacoEl = document.getElementById('monaco-editor-container');
        const fallbackEl = getFallbackElement();
        if (monacoEl) {
            monacoEl.classList.add('d-none');
        }
        if (fallbackEl) {
            fallbackEl.classList.remove('d-none');
            fallbackEl.value = currentCode;
            fallbackEl.style.fontSize = `${currentFontSize}px`;
            if (!fallbackWired) {
                fallbackWired = true;
                fallbackEl.addEventListener('input', () => {
                    currentCode = fallbackEl.value;
                    if (currentLanguage) {
                        draftsByKey.set(currentLanguage.key, currentCode);
                    }
                    if (typeof onChangeCallback === 'function') {
                        onChangeCallback(currentCode);
                    }
                });
                fallbackEl.addEventListener('keydown', (event) => {
                    if ((event.ctrlKey || event.metaKey) && event.key === 'Enter') {
                        event.preventDefault();
                        if (typeof onRunShortcutCallback === 'function') {
                            onRunShortcutCallback();
                        }
                    } else if ((event.ctrlKey || event.metaKey) && !event.shiftKey && event.key.toLowerCase() === 'z') {
                        if (fallbackUndoStack.length > 0) {
                            event.preventDefault();
                            const previous = fallbackUndoStack.pop();
                            fallbackEl.value = previous;
                            currentCode = previous;
                            if (currentLanguage) {
                                draftsByKey.set(currentLanguage.key, previous);
                            }
                            if (typeof onChangeCallback === 'function') {
                                onChangeCallback(previous);
                            }
                        }
                    } else if (event.key === 'Tab') {
                        event.preventDefault();
                        const start = fallbackEl.selectionStart;
                        const end = fallbackEl.selectionEnd;
                        fallbackEl.value = fallbackEl.value.substring(0, start) + '    ' + fallbackEl.value.substring(end);
                        fallbackEl.selectionStart = fallbackEl.selectionEnd = start + 4;
                        fallbackEl.dispatchEvent(new Event('input'));
                    }
                });
            }
        }
    }

    function registerObsidianTheme() {
        if (!window.monaco || !window.monaco.editor) {
            return;
        }
        window.monaco.editor.defineTheme('codex-obsidian', {
            base: 'vs-dark',
            inherit: true,
            rules: [
                { token: 'comment', foreground: '6b7280', fontStyle: 'italic' },
                { token: 'keyword', foreground: 'e87d52' },
                { token: 'keyword.control', foreground: 'e87d52' },
                { token: 'storage.type', foreground: 'e87d52' },
                { token: 'string', foreground: 'e8a87c' },
                { token: 'number', foreground: 'fbbf24' },
                { token: 'type', foreground: 'fbbf24' },
                { token: 'type.identifier', foreground: 'fbbf24' },
                { token: 'identifier', foreground: 'e4e4e7' },
                { token: 'function', foreground: '7dd3fc' },
                { token: 'delimiter', foreground: 'a1a1aa' },
                { token: 'operator', foreground: 'd4d4d8' }
            ],
            colors: {
                'editor.background': '#141416',
                'editor.foreground': '#e4e4e7',
                'editor.lineHighlightBackground': '#1c1c20',
                'editor.lineHighlightBorder': '#242429',
                'editorLineNumber.foreground': '#52525b',
                'editorLineNumber.activeForeground': '#a1a1aa',
                'editorCursor.foreground': '#e86b35',
                'editor.selectionBackground': '#e86b3533',
                'editor.inactiveSelectionBackground': '#e86b351f',
                'editorGutter.background': '#141416',
                'editorIndentGuide.background1': '#242429',
                'editorIndentGuide.activeBackground1': '#3f3f46',
                'editorWidget.background': '#1e1e22',
                'editorWidget.border': '#2e2e35'
            }
        });
    }

    function init(options = {}) {
        onChangeCallback = options.onChange || null;
        onCursorCallback = options.onCursorChange || null;
        onRunShortcutCallback = options.onRunShortcut || null;
        onLangPaletteShortcutCallback = options.onLangPaletteShortcut || null;
        currentTheme = options.initialTheme || 'codex-obsidian';
        currentFontSize = options.initialFontSize || 14;

        if (typeof window.require !== 'function') {
            activateFallbackEditor();
            return;
        }

        try {
            monacoInitTimer = window.setTimeout(() => {
                if (!monacoLoaded && !fallbackMode) {
                    activateFallbackEditor();
                }
            }, 6000);

            window.require.config({ paths: { vs: MONACO_CDN_BASE } });
            window.require(
                ['vs/editor/editor.main'],
                () => {
                    if (monacoInitTimer !== null) {
                        window.clearTimeout(monacoInitTimer);
                        monacoInitTimer = null;
                    }
                    if (fallbackMode) {
                        return;
                    }
                    const container = document.getElementById('monaco-editor-container');
                    if (!container || !window.monaco) {
                        activateFallbackEditor();
                        return;
                    }

                    registerObsidianTheme();

                    monacoEditor = window.monaco.editor.create(container, {
                        value: currentCode,
                        language: currentLanguage ? currentLanguage.monacoLanguage : 'plaintext',
                        theme: currentTheme,
                        fontSize: currentFontSize,
                        fontFamily: "'JetBrains Mono', 'Fira Code', 'Cascadia Code', Consolas, monospace",
                        fontLigatures: true,
                        automaticLayout: true,
                        minimap: { enabled: false },
                        scrollBeyondLastLine: false,
                        lineNumbers: 'on',
                        roundedSelection: true,
                        autoIndent: 'full',
                        tabSize: 4,
                        insertSpaces: true,
                        matchBrackets: 'always',
                        bracketPairColorization: { enabled: true },
                        quickSuggestions: true,
                        suggestOnTriggerCharacters: true,
                        renderLineHighlight: 'all',
                        padding: { top: 12, bottom: 12 }
                    });

                    monacoLoaded = true;
                    hideLoadingOverlay();

                    monacoEditor.onDidChangeModelContent(() => {
                        currentCode = monacoEditor.getValue();
                        if (currentLanguage) {
                            draftsByKey.set(currentLanguage.key, currentCode);
                        }
                        if (typeof onChangeCallback === 'function') {
                            onChangeCallback(currentCode);
                        }
                    });

                    monacoEditor.onDidChangeCursorPosition((event) => {
                        if (typeof onCursorCallback === 'function' && event.position) {
                            onCursorCallback(event.position.lineNumber, event.position.column);
                        }
                    });

                    monacoEditor.addCommand(
                        window.monaco.KeyMod.CtrlCmd | window.monaco.KeyCode.Enter,
                        () => {
                            if (typeof onRunShortcutCallback === 'function') {
                                onRunShortcutCallback();
                            }
                        }
                    );

                    monacoEditor.addCommand(
                        window.monaco.KeyMod.CtrlCmd | window.monaco.KeyCode.KeyK,
                        () => {
                            if (typeof onLangPaletteShortcutCallback === 'function') {
                                onLangPaletteShortcutCallback();
                            }
                        }
                    );

                    if (typeof onChangeCallback === 'function') {
                        onChangeCallback(currentCode);
                    }
                },
                () => {
                    activateFallbackEditor();
                }
            );
        } catch (err) {
            activateFallbackEditor();
        }
    }

    function getCode() {
        if (monacoLoaded && monacoEditor) {
            return monacoEditor.getValue();
        }
        if (fallbackMode) {
            const el = getFallbackElement();
            return el ? el.value : currentCode;
        }
        return currentCode;
    }

    function setCode(value) {
        const nextValue = value != null ? value : '';
        currentCode = nextValue;
        if (currentLanguage) {
            draftsByKey.set(currentLanguage.key, nextValue);
        }
        if (monacoLoaded && monacoEditor) {
            monacoEditor.setValue(nextValue);
        } else if (fallbackMode) {
            const el = getFallbackElement();
            if (el) {
                el.value = nextValue;
            }
        }
        if (typeof onChangeCallback === 'function') {
            onChangeCallback(nextValue);
        }
    }

    /**
     * Replaces editor contents while preserving a single-step Ctrl+Z undo entry.
     */
    function applyCodePreservingUndo(value) {
        const nextValue = value != null ? value : '';
        if (monacoLoaded && monacoEditor) {
            const model = monacoEditor.getModel();
            if (model) {
                monacoEditor.focus();
                monacoEditor.pushUndoStop();
                monacoEditor.executeEdits('intent-mode', [{
                    range: model.getFullModelRange(),
                    text: nextValue,
                    forceMoveMarkers: true
                }]);
                monacoEditor.pushUndoStop();
                currentCode = monacoEditor.getValue();
                if (currentLanguage) {
                    draftsByKey.set(currentLanguage.key, currentCode);
                }
                if (typeof onChangeCallback === 'function') {
                    onChangeCallback(currentCode);
                }
                return true;
            }
        }

        if (fallbackMode) {
            fallbackUndoStack.push(getCode());
            setCode(nextValue);
            focus();
            return true;
        }

        setCode(nextValue);
        return true;
    }

    /**
     * Switches Monaco language mode without unexpectedly deleting user-written code.
     * Saves the active language draft and restores any existing draft for the next language,
     * or loads the starter template if the target language has not been edited yet.
     */
    function switchLanguage(nextLanguage) {
        if (!nextLanguage) {
            return;
        }
        if (currentLanguage) {
            draftsByKey.set(currentLanguage.key, getCode());
        }

        currentLanguage = nextLanguage;
        const targetCode = draftsByKey.has(nextLanguage.key)
            ? draftsByKey.get(nextLanguage.key)
            : (nextLanguage.starterCode || '');

        currentCode = targetCode;

        if (monacoLoaded && monacoEditor && window.monaco) {
            const model = monacoEditor.getModel();
            if (model) {
                window.monaco.editor.setModelLanguage(model, nextLanguage.monacoLanguage || 'plaintext');
            }
            if (monacoEditor.getValue() !== targetCode) {
                monacoEditor.setValue(targetCode);
            }
        } else if (fallbackMode) {
            const el = getFallbackElement();
            if (el) {
                el.value = targetCode;
            }
        }

        if (typeof onChangeCallback === 'function') {
            onChangeCallback(targetCode);
        }
    }

    function resetToStarter(language) {
        if (!language) {
            return;
        }
        const starter = language.starterCode || '';
        draftsByKey.set(language.key, starter);
        setCode(starter);
    }

    function isModifiedFromStarter(language) {
        if (!language) {
            return false;
        }
        return normalizeLineEndings(getCode()) !== normalizeLineEndings(language.starterCode || '');
    }

    function setTheme(themeName) {
        currentTheme = themeName || 'vs-dark';
        if (monacoLoaded && window.monaco) {
            window.monaco.editor.setTheme(currentTheme);
        }
    }

    function setFontSize(fontSize) {
        currentFontSize = Math.max(11, Math.min(24, Number(fontSize) || 14));
        if (monacoLoaded && monacoEditor) {
            monacoEditor.updateOptions({ fontSize: currentFontSize });
        } else if (fallbackMode) {
            const el = getFallbackElement();
            if (el) {
                el.style.fontSize = `${currentFontSize}px`;
            }
        }
        return currentFontSize;
    }

    function triggerFindAndReplace() {
        if (monacoLoaded && monacoEditor) {
            monacoEditor.focus();
            monacoEditor.trigger('codex-toolbar', 'editor.action.startFindReplaceAction', null);
        } else if (fallbackMode) {
            const el = getFallbackElement();
            if (el) {
                el.focus();
            }
        }
    }

    function layout() {
        if (monacoLoaded && monacoEditor) {
            monacoEditor.layout();
        }
    }

    function focus() {
        if (monacoLoaded && monacoEditor) {
            monacoEditor.focus();
        } else if (fallbackMode) {
            const el = getFallbackElement();
            if (el) {
                el.focus();
            }
        }
    }

    return {
        init,
        getCode,
        setCode,
        applyCodePreservingUndo,
        switchLanguage,
        resetToStarter,
        isModifiedFromStarter,
        setTheme,
        setFontSize,
        triggerFindAndReplace,
        layout,
        focus
    };
})();
