package com.florafusion.service.payment;

import com.fasterxml.jackson.databind.*;
import com.florafusion.dto.order.CreateOrderRequest;
import com.florafusion.entity.PaymentAttempt;
import com.florafusion.exception.BadRequestException;
import com.florafusion.repository.PaymentAttemptRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@Service
public class RazorpayGatewayService {
    private final PaymentAttemptRepository attempts;
    private final ObjectMapper mapper;
    private final RestClient client;
    private final String keyId;
    private final String keySecret;

    public record PaymentIntent(String orderId, long amount, String currency, String keyId) {}

    public RazorpayGatewayService(PaymentAttemptRepository attempts, ObjectMapper mapper,
            @Value("${RAZORPAY_KEY_ID:}") String keyId,
            @Value("${RAZORPAY_KEY_SECRET:}") String keySecret) {
        this.attempts = attempts;
        this.mapper = mapper;
        this.keyId = keyId;
        this.keySecret = keySecret;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(15000);
        this.client = RestClient.builder().baseUrl("https://api.razorpay.com/v1")
                .requestFactory(factory)
                .defaultHeaders(headers -> headers.setBasicAuth(keyId, keySecret)).build();
    }

    private void requireConfigured() {
        // This local integration deliberately permits only test credentials.
        if (!keyId.startsWith("rzp_test_") || keySecret.isBlank()) {
            throw new BadRequestException("Razorpay test credentials are not configured on the server.");
        }
    }

    @Transactional
    public PaymentIntent create(CreateOrderRequest checkout, UUID userId, BigDecimal total) {
        requireConfigured();
        long amount = total.movePointRight(2).longValueExact();
        if (amount <= 0) throw new BadRequestException("Payment amount must be positive.");
        String receipt = "FF-" + UUID.randomUUID();
        JsonNode result;
        try {
            result = client.post().uri("/orders").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .body(Map.of("amount", amount, "currency", "INR", "receipt", receipt))
                    .retrieve().body(JsonNode.class);
        } catch (Exception e) {
            throw new BadRequestException("Could not create a Razorpay test order. Check the server credentials and try again.");
        }
        if (result == null || !result.path("id").asText().startsWith("order_")
                || result.path("amount").asLong(-1) != amount || !"INR".equals(result.path("currency").asText())) {
            throw new BadRequestException("Razorpay returned an invalid payment order.");
        }
        PaymentAttempt attempt = new PaymentAttempt();
        attempt.setGatewayOrderId(result.path("id").asText());
        attempt.setCheckoutHash(checkoutHash(checkout, userId));
        attempt.setAmountPaise(amount);
        attempt.setCurrency("INR");
        attempt.setCreatedAt(Instant.now());
        attempts.save(attempt);
        return new PaymentIntent(attempt.getGatewayOrderId(), amount, "INR", keyId);
    }

    @Transactional
    public String completedOrder(CreateOrderRequest checkout, UUID userId) {
        if (checkout.razorpayOrderId() == null) return null;
        PaymentAttempt attempt = attempts.findForUpdate(checkout.razorpayOrderId()).orElse(null);
        if (attempt == null || attempt.getConsumedAt() == null) return null;
        if (!attempt.getCheckoutHash().equals(checkoutHash(checkout, userId))
                || !Objects.equals(attempt.getPaymentId(), checkout.paymentReference())
                || !validSignature(attempt.getGatewayOrderId(), checkout.paymentReference(), checkout.razorpaySignature(), keySecret)) {
            throw new BadRequestException("Payment does not belong to this checkout.");
        }
        return attempt.getOrderNumber();
    }

    @Transactional
    public void verifyAndConsume(CreateOrderRequest checkout, UUID userId, BigDecimal total, String orderNumber) {
        requireConfigured();
        if (checkout.razorpayOrderId() == null || checkout.paymentReference() == null
                || !checkout.razorpayOrderId().matches("order_[A-Za-z0-9]+")
                || !checkout.paymentReference().matches("pay_[A-Za-z0-9]+")) {
            throw new BadRequestException("A server-created Razorpay order and payment are required.");
        }
        PaymentAttempt attempt = attempts.findForUpdate(checkout.razorpayOrderId())
                .orElseThrow(() -> new BadRequestException("Unknown payment order. Start checkout again."));
        if (!attempt.getCheckoutHash().equals(checkoutHash(checkout, userId))) {
            throw new BadRequestException("Payment does not belong to this checkout.");
        }
        if (attempt.getConsumedAt() != null) throw new BadRequestException("This payment was already used for an order.");
        if (attempt.getAmountPaise() != total.movePointRight(2).longValueExact()) {
            throw new BadRequestException("Checkout prices changed after payment. Contact support before paying again.");
        }
        if (!validSignature(attempt.getGatewayOrderId(), checkout.paymentReference(), checkout.razorpaySignature(), keySecret)) {
            throw new BadRequestException("Payment signature verification failed.");
        }
        JsonNode payment;
        try {
            payment = client.get().uri("/payments/{id}", checkout.paymentReference()).retrieve().body(JsonNode.class);
        } catch (Exception e) {
            throw new BadRequestException("Unable to confirm payment status. Do not pay again; retry confirmation or contact support.");
        }
        if (payment == null || !checkout.paymentReference().equals(payment.path("id").asText())
                || !attempt.getGatewayOrderId().equals(payment.path("order_id").asText())
                || payment.path("amount").asLong(-1) != attempt.getAmountPaise()
                || !attempt.getCurrency().equals(payment.path("currency").asText())
                || !"captured".equals(payment.path("status").asText()) || !payment.path("captured").asBoolean()) {
            throw new BadRequestException("Payment is not captured for the expected order, amount and currency. Do not pay again; check Razorpay capture settings.");
        }
        attempt.setPaymentId(checkout.paymentReference());
        attempt.setConsumedAt(Instant.now());
        attempt.setOrderNumber(orderNumber);
        attempts.save(attempt);
    }

    String checkoutHash(CreateOrderRequest request, UUID userId) {
        try {
            // Only immutable checkout inputs are bound; callback proof fields are excluded.
            Map<String, Object> binding = new LinkedHashMap<>();
            binding.put("items", request.items());
            binding.put("shippingAddress", request.shippingAddress());
            binding.put("couponCode", request.couponCode());
            binding.put("paymentMethod", request.paymentMethod());
            binding.put("deliveryMethod", request.deliveryMethod() == null ? "Standard" : request.deliveryMethod());
            binding.put("guestEmail", request.guestEmail());
            binding.put("userId", userId == null ? null : userId.toString());
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(binding)));
        } catch (Exception e) { throw new BadRequestException("Could not bind checkout to payment."); }
    }

    static boolean validSignature(String orderId, String paymentId, String signature, String secret) {
        if (signature == null || !signature.matches("[0-9a-fA-F]{64}")) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = mac.doFinal((orderId + "|" + paymentId).getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(expected, HexFormat.of().parseHex(signature));
        } catch (Exception e) { return false; }
    }
}
