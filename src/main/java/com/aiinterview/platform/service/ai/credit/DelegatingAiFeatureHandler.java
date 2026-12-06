package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;

import java.util.Objects;
import java.util.function.BiFunction;

/** Small adapter for legacy services while they are moved to the common metering template. */
public final class DelegatingAiFeatureHandler<T> implements AiFeatureHandler<T> {

    private final String featureCode;
    private final BiFunction<Object, String, AiCompletionRequest> requestBuilder;
    private final java.util.function.Function<AiResponse, T> responseParser;

    public DelegatingAiFeatureHandler(String featureCode,
                                      BiFunction<Object, String, AiCompletionRequest> requestBuilder,
                                      java.util.function.Function<AiResponse, T> responseParser) {
        this.featureCode = Objects.requireNonNull(featureCode);
        this.requestBuilder = Objects.requireNonNull(requestBuilder);
        this.responseParser = Objects.requireNonNull(responseParser);
    }

    @Override
    public String featureCode() {
        return featureCode;
    }

    @Override
    public AiCompletionRequest buildRequest(Object input, String retryFeedback) {
        return requestBuilder.apply(input, retryFeedback);
    }

    @Override
    public T parse(AiResponse response) {
        return responseParser.apply(response);
    }
}
