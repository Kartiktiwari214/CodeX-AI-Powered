package com.codex.compiler.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ExecutionStatusMapperTest {

    private final ExecutionStatusMapper mapper = new ExecutionStatusMapper();

    @Test
    void mapsAllJudge0StatusesCorrectly() {
        assertThat(mapper.map(1, "In Queue").label()).isEqualTo("Processing");
        assertThat(mapper.map(1, "In Queue").terminal()).isFalse();

        assertThat(mapper.map(2, "Processing").label()).isEqualTo("Processing");
        assertThat(mapper.map(2, "Processing").terminal()).isFalse();

        assertThat(mapper.map(3, "Accepted").label()).isEqualTo("Accepted");
        assertThat(mapper.map(3, "Accepted").terminal()).isTrue();

        assertThat(mapper.map(5, "Time Limit Exceeded").label()).isEqualTo("Time Limit Exceeded");
        assertThat(mapper.map(5, "Time Limit Exceeded").terminal()).isTrue();

        assertThat(mapper.map(6, "Compilation Error").label()).isEqualTo("Compilation Error");
        assertThat(mapper.map(6, "Compilation Error").terminal()).isTrue();

        for (int id = 7; id <= 12; id++) {
            assertThat(mapper.map(id, null).label()).isEqualTo("Runtime Error");
            assertThat(mapper.map(id, null).terminal()).isTrue();
        }

        assertThat(mapper.map(13, "Internal Error").label()).isEqualTo("Internal Execution Error");
        assertThat(mapper.map(14, "Exec Format Error").label()).isEqualTo("Internal Execution Error");
    }
}
