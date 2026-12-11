package com.ratedplay.booking;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * Stripe over its REST API (no SDK dependency). Idempotency-Key headers make retries safe;
 * webhook signatures are verified with HMAC-SHA256 and a replay-tolerance window.
 */
@Component
public class StripePaymentGateway implements PaymentGateway {

    private static final Duration SIGNATURE_TOLERANCE = Duration.ofMinutes(5);

    private final RestClient client;
    private final String webhookSecret;
    private final ObjectMapper mapper;
    private final Clock clock;

    public StripePaymentGateway(@Value("${ratedplay.stripe.api-key}") String apiKey,
                                @Value("${ratedplay.stripe.webhook-secret}") String webhookSecret,
                                @Value("${ratedplay.stripe.base-url:https://api.stripe.com}") String baseUrl,
                                ObjectMapper mapper, Clock clock) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.client = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .build();
        this.webhookSecret = webhookSecret;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Override
    public PaymentIntent createIntent(UUID bookingId, long amountMinor, String currency) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("amount", Long.toString(amountMinor));
        form.add("currency", currency.toLowerCase());
        form.add("automatic_payment_methods[enabled]", "true");
        form.add("metadata[booking_id]", bookingId.toString());
        JsonNode body = client.post().uri("/v1/payment_intents")
                .header("Idempotency-Key", "booking-" + bookingId)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(JsonNode.class);
        return new PaymentIntent(body.get("id").asText(), body.get("client_secret").asText());
    }

    @Override
    public void refund(String paymentIntentId, long amountMinor, String idempotencyKey) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("payment_intent", paymentIntentId);
        form.add("amount", Long.toString(amountMinor));
        client.post().uri("/v1/refunds")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .toBodilessEntity();
    }

    @Override
    public Optional<WebhookEvent> verifyAndParse(String payload, String signatureHeader) {
        if (signatureHeader == null) {
            return Optional.empty();
        }
        String timestamp = null;
        String signature = null;
        for (String part : signatureHeader.split(",")) {
            String[] kv = part.split("=", 2);
            if (kv.length == 2 && kv[0].equals("t")) {
                timestamp = kv[1];
            } else if (kv.length == 2 && kv[0].equals("v1") && signature == null) {
                signature = kv[1];
            }
        }
        if (timestamp == null || signature == null) {
            return Optional.empty();
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        if (Math.abs(clock.instant().getEpochSecond() - ts) > SIGNATURE_TOLERANCE.toSeconds()) {
            return Optional.empty();
        }
        String expected = hmacHex(timestamp + "." + payload);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8))) {
            return Optional.empty();
        }
        try {
            JsonNode node = mapper.readTree(payload);
            return Optional.of(new WebhookEvent(node.path("id").asText(), node.path("type").asText(),
                    node.path("data").path("object").path("id").asText()));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private String hmacHex(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC unavailable", e);
        }
    }
}
