package com.base13.sudasa.core.ai;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.NotFoundException;
import com.anthropic.errors.PermissionDeniedException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.helpers.BetaMessageAccumulator;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaRawMessageStreamEvent;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.MessageCreateParams;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Iterator;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;

final class ClaudeProvider implements AiProvider {

    private final String key;
    private final String address;

    /** {@code address} is null except in tests. */
    ClaudeProvider(String key, String address) {
        this.key = key;
        this.address = address;
    }

    @Override public AiReply ask(AiRequest request, String model, Consumer<String> piece, BooleanSupplier cancelled) throws IOException {
        MessageCreateParams.Builder params = MessageCreateParams.builder().model(model).maxTokens(MAX_OUTPUT).system(request.instructions());
        if (!model.contains("haiku")) {
            // If Claude's safety check declines by mistake, another Claude model answers instead.
            params.addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01).fallbacksDefault();
        }
        params.outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.MEDIUM).build());
        for (AiRequest.Turn t : request.earlier()) params.addUserMessage(t.question()).addAssistantMessage(t.answer());
        params.addUserMessage(request.message());

        AnthropicOkHttpClient.Builder builder = AnthropicOkHttpClient.builder().apiKey(key);
        if (address != null) builder.baseUrl(address);
        AnthropicClient client = builder.build();
        BetaMessageAccumulator whole = BetaMessageAccumulator.create();
        try (StreamResponse<BetaRawMessageStreamEvent> stream = client.beta().messages().createStreaming(params.build())) {
            for (Iterator<BetaRawMessageStreamEvent> events = stream.stream().iterator(); events.hasNext(); ) {
                if (cancelled.getAsBoolean()) throw new InterruptedIOException();
                BetaRawMessageStreamEvent event = events.next();
                whole.accumulate(event);
                event.contentBlockDelta().flatMap(d -> d.delta().text()).ifPresent(t -> piece.accept(t.text()));
            }
        } catch (UnauthorizedException e) {
            throw new AiException("Claude did not accept the key. Check it in Settings, under AI.", e);
        } catch (PermissionDeniedException e) {
            throw new AiException("This key is not allowed to use " + model + ".", e);
        } catch (NotFoundException e) {
            throw new AiException("Claude has no model called " + model + ". Check the name in Settings, under AI.", e);
        } catch (RateLimitException e) {
            throw new AiException("Claude is limiting requests for your account. Wait a minute and try again.", e);
        } catch (AnthropicServiceException e) {
            throw new AiException(e.statusCode() >= 500 ? "Claude is busy or having problems. Try again shortly."
                    : "Claude refused the request: " + e.getMessage(), e);
        } catch (AnthropicIoException e) {
            throw new AiException("Claude could not be reached. Check your internet connection.", e);
        } catch (AnthropicException e) {
            throw new AiException("Claude's answer could not be read.", e);
        } finally {
            client.close();
        }
        BetaMessage message = whole.message();
        if (message.stopReason().filter(BetaStopReason.REFUSAL::equals).isPresent()) {
            throw new AiException("Claude declined to answer this question.");
        }
        String text = message.content().stream().flatMap(b -> b.text().stream()).map(t -> t.text()).collect(Collectors.joining());
        long input = message.usage().inputTokens() + message.usage().cacheReadInputTokens().orElse(0L) + message.usage().cacheCreationInputTokens().orElse(0L);
        return new AiReply(text, message.model().asString(), input, message.usage().outputTokens(),
                message.stopReason().filter(BetaStopReason.MAX_TOKENS::equals).isEmpty());
    }
}
