package com.codex.compiler.explaincode.service;

import com.codex.compiler.explaincode.dto.ExplainCodeRequest;
import com.codex.compiler.explaincode.dto.ExplainCodeResponse;

public interface CodeExplanationService {

    ExplainCodeResponse explainCode(ExplainCodeRequest request, String clientIp);
}
