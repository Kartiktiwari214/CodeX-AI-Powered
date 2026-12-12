/**
 * CodeXCompiler — Handles backend API requests and asynchronous Judge0 token polling
 * with clean timer lifecycle management and duplicate-execution protection.
 */
window.CodeXCompiler = (() => {
    let isExecuting = false;
    let activePollTimer = null;
    let activeMaxDurationTimer = null;
    let activeAbortController = null;
    let cancelled = false;

    function clearTimersAndRequests() {
        if (activePollTimer !== null) {
            window.clearTimeout(activePollTimer);
            activePollTimer = null;
        }
        if (activeMaxDurationTimer !== null) {
            window.clearTimeout(activeMaxDurationTimer);
            activeMaxDurationTimer = null;
        }
        if (activeAbortController) {
            activeAbortController.abort();
            activeAbortController = null;
        }
    }

    window.addEventListener('beforeunload', () => {
        cancelled = true;
        clearTimersAndRequests();
    });

    async function parseApiError(response) {
        try {
            const payload = await response.json();
            if (payload && payload.validationErrors) {
                const details = Object.values(payload.validationErrors).join(' ');
                return payload.message ? `${payload.message} (${details})` : details;
            }
            if (payload && payload.message) {
                return payload.message;
            }
        } catch (ignored) {
            // Fall back to HTTP status text when response body is not JSON
        }
        return `Request failed with HTTP status ${response.status}`;
    }

    async function fetchHealth() {
        const controller = new AbortController();
        const timeoutId = window.setTimeout(() => controller.abort(), 6000);
        try {
            const response = await fetch('/api/health', {
                method: 'GET',
                headers: { Accept: 'application/json' },
                signal: controller.signal
            });
            if (!response.ok) {
                throw new Error(await parseApiError(response));
            }
            return await response.json();
        } finally {
            window.clearTimeout(timeoutId);
        }
    }

    async function fetchLanguages(forceRefresh = false) {
        const controller = new AbortController();
        const timeoutId = window.setTimeout(() => controller.abort(), 15000);
        const url = forceRefresh ? '/api/languages?refresh=true' : '/api/languages';
        try {
            const response = await fetch(url, {
                method: 'GET',
                headers: { Accept: 'application/json' },
                signal: controller.signal
            });
            if (!response.ok) {
                const message = await parseApiError(response);
                const error = new Error(message);
                error.httpStatus = response.status;
                throw error;
            }
            return await response.json();
        } catch (err) {
            if (err && err.name === 'AbortError') {
                throw new Error('Timed out while loading programming languages from the backend.');
            }
            throw err;
        } finally {
            window.clearTimeout(timeoutId);
        }
    }

    function isBusy() {
        return isExecuting;
    }

    function stopExecution(onCancelled) {
        if (!isExecuting) {
            return false;
        }
        cancelled = true;
        clearTimersAndRequests();
        isExecuting = false;
        if (typeof onCancelled === 'function') {
            onCancelled();
        }
        return true;
    }

    async function executeCode({
        languageId,
        sourceCode,
        stdin,
        pollIntervalMs = 750,
        maxPollDurationMs = 25000,
        onSubmitted,
        onPollingUpdate,
        onComplete,
        onError,
        onCancelled
    }) {
        if (isExecuting) {
            return;
        }

        isExecuting = true;
        cancelled = false;
        clearTimersAndRequests();

        const startedAt = Date.now();
        let timedOutOverall = false;
        activeAbortController = new AbortController();

        activeMaxDurationTimer = window.setTimeout(() => {
            if (!isExecuting || cancelled) {
                return;
            }
            timedOutOverall = true;
            clearTimersAndRequests();
            isExecuting = false;
            if (typeof onError === 'function') {
                onError('Execution polling timed out before Judge0 returned a final result. Please try again.');
            }
        }, maxPollDurationMs);

        try {
            const submitTimeout = window.setTimeout(() => {
                if (activeAbortController) {
                    activeAbortController.abort();
                }
            }, 15000);

            let submitResponse;
            try {
                submitResponse = await fetch('/api/execute', {
                    method: 'POST',
                    headers: {
                        Accept: 'application/json',
                        'Content-Type': 'application/json'
                    },
                    body: JSON.stringify({
                        languageId,
                        sourceCode,
                        stdin: stdin || ''
                    }),
                    signal: activeAbortController.signal
                });
            } finally {
                window.clearTimeout(submitTimeout);
            }

            if (!submitResponse.ok) {
                throw new Error(await parseApiError(submitResponse));
            }

            const submission = await submitResponse.json();
            if (cancelled || timedOutOverall) {
                return;
            }
            if (!submission || !submission.token) {
                throw new Error('Backend did not return a valid submission token.');
            }

            if (typeof onSubmitted === 'function') {
                onSubmitted(submission);
            }

            const pollOnce = async () => {
                if (cancelled || timedOutOverall) {
                    return;
                }

                if (Date.now() - startedAt > maxPollDurationMs) {
                    clearTimersAndRequests();
                    isExecuting = false;
                    if (typeof onError === 'function') {
                        onError('Execution polling timed out before Judge0 returned a final result. Please try again.');
                    }
                    return;
                }

                activeAbortController = new AbortController();
                const pollTimeout = window.setTimeout(() => {
                    if (activeAbortController) {
                        activeAbortController.abort();
                    }
                }, 15000);

                try {
                    const resultResponse = await fetch(`/api/result/${encodeURIComponent(submission.token)}`, {
                        method: 'GET',
                        headers: { Accept: 'application/json' },
                        signal: activeAbortController.signal
                    });

                    if (!resultResponse.ok) {
                        throw new Error(await parseApiError(resultResponse));
                    }

                    const result = await resultResponse.json();
                    if (cancelled || timedOutOverall) {
                        return;
                    }

                    if (result.terminal) {
                        clearTimersAndRequests();
                        isExecuting = false;
                        if (typeof onComplete === 'function') {
                            onComplete(result);
                        }
                        return;
                    }

                    if (typeof onPollingUpdate === 'function') {
                        onPollingUpdate(result);
                    }

                    activePollTimer = window.setTimeout(pollOnce, pollIntervalMs);
                } catch (err) {
                    if (err && err.name === 'AbortError' && (cancelled || timedOutOverall)) {
                        return;
                    }
                    clearTimersAndRequests();
                    isExecuting = false;
                    const message = (err && err.name === 'AbortError')
                        ? 'Timed out waiting for Judge0 execution status response.'
                        : (err && err.message ? err.message : 'Failed while polling execution status.');
                    if (typeof onError === 'function') {
                        onError(message);
                    }
                } finally {
                    window.clearTimeout(pollTimeout);
                }
            };

            activePollTimer = window.setTimeout(pollOnce, Math.min(350, pollIntervalMs));
        } catch (err) {
            if (err && err.name === 'AbortError' && cancelled) {
                if (typeof onCancelled === 'function') {
                    onCancelled();
                }
                return;
            }
            if (timedOutOverall) {
                return;
            }
            clearTimersAndRequests();
            isExecuting = false;
            const message = (err && err.name === 'AbortError')
                ? 'Code submission timed out while contacting the compiler backend.'
                : (err && err.message ? err.message : 'Code execution submission failed.');
            if (typeof onError === 'function') {
                onError(message);
            }
        }
    }

    return {
        fetchHealth,
        fetchLanguages,
        executeCode,
        stopExecution,
        isBusy
    };
})();
