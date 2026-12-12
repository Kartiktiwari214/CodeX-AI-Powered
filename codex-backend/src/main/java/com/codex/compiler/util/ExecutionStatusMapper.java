package com.codex.compiler.util;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Maps Judge0 numeric status IDs to normalized CodeX execution statuses.
 * Uses a HashMap for O(1) lookup of status classification and terminal-state checks.
 */
@Component
public class ExecutionStatusMapper {

    public static final String STATUS_PROCESSING = "Processing";
    public static final String STATUS_ACCEPTED = "Accepted";
    public static final String STATUS_WRONG_ANSWER = "Wrong Answer";
    public static final String STATUS_TIME_LIMIT_EXCEEDED = "Time Limit Exceeded";
    public static final String STATUS_COMPILATION_ERROR = "Compilation Error";
    public static final String STATUS_RUNTIME_ERROR = "Runtime Error";
    public static final String STATUS_INTERNAL_ERROR = "Internal Execution Error";

    public record MappedStatus(String label, String defaultDescription, boolean terminal) {
    }

    private final Map<Integer, MappedStatus> statusLookup;

    public ExecutionStatusMapper() {
        Map<Integer, MappedStatus> map = new HashMap<>();
        map.put(1, new MappedStatus(STATUS_PROCESSING, "In Queue", false));
        map.put(2, new MappedStatus(STATUS_PROCESSING, "Processing", false));
        map.put(3, new MappedStatus(STATUS_ACCEPTED, "Accepted", true));
        map.put(4, new MappedStatus(STATUS_WRONG_ANSWER, "Wrong Answer", true));
        map.put(5, new MappedStatus(STATUS_TIME_LIMIT_EXCEEDED, "Time Limit Exceeded", true));
        map.put(6, new MappedStatus(STATUS_COMPILATION_ERROR, "Compilation Error", true));
        map.put(7, new MappedStatus(STATUS_RUNTIME_ERROR, "Runtime Error (SIGSEGV)", true));
        map.put(8, new MappedStatus(STATUS_RUNTIME_ERROR, "Runtime Error (SIGXFSZ)", true));
        map.put(9, new MappedStatus(STATUS_RUNTIME_ERROR, "Runtime Error (SIGFPE)", true));
        map.put(10, new MappedStatus(STATUS_RUNTIME_ERROR, "Runtime Error (SIGABRT)", true));
        map.put(11, new MappedStatus(STATUS_RUNTIME_ERROR, "Runtime Error (NZEC)", true));
        map.put(12, new MappedStatus(STATUS_RUNTIME_ERROR, "Runtime Error (Other)", true));
        map.put(13, new MappedStatus(STATUS_INTERNAL_ERROR, "Internal Error", true));
        map.put(14, new MappedStatus(STATUS_INTERNAL_ERROR, "Exec Format Error", true));
        this.statusLookup = Map.copyOf(map);
    }

    public MappedStatus map(Integer statusId, String rawDescription) {
        if (statusId == null) {
            return new MappedStatus(STATUS_INTERNAL_ERROR,
                    rawDescription != null ? rawDescription : "Unknown Status", true);
        }
        MappedStatus known = statusLookup.get(statusId);
        if (known != null) {
            String description = (rawDescription != null && !rawDescription.isBlank())
                    ? rawDescription
                    : known.defaultDescription();
            return new MappedStatus(known.label(), description, known.terminal());
        }
        if (statusId > 2 && statusId < 13) {
            return new MappedStatus(STATUS_RUNTIME_ERROR,
                    rawDescription != null ? rawDescription : "Runtime Error", true);
        }
        return new MappedStatus(STATUS_INTERNAL_ERROR,
                rawDescription != null ? rawDescription : "Internal Execution Error", statusId > 2);
    }
}
