package com.florafusion.service.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.florafusion.dto.order.*;
import com.florafusion.entity.PaymentAttempt;
import com.florafusion.exception.BadRequestException;
import com.florafusion.repository.PaymentAttemptRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class RazorpayGatewayServiceTest {
    private static final String SIGNATURE = "bcf60ad3d5d68312ea3c7211ffdbd2b5fd65aeedaa787f5285128f93d67a43d5";
    private RazorpayGatewayService gateway;
    private PaymentAttemptRepository attempts;
    private MockRestServiceServer server;
    private PaymentAttempt storedAttempt;
    private List<PaymentAttempt> saves;
    private final UUID userId = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private CreateOrderRequest checkout(String signature) {
        return new CreateOrderRequest(List.of(new OrderItemRequest("plant-1", 1)),
                new ShippingAddressDto("Test", "9999999999", "Test street", "Pune", "Maharashtra", "411001"),
                "Razorpay (Card)", null, null, null, "pay_test", "order_test", signature, "Standard");
    }

    @BeforeEach void setup() {
        saves = new ArrayList<>();
        attempts = (PaymentAttemptRepository) java.lang.reflect.Proxy.newProxyInstance(
                PaymentAttemptRepository.class.getClassLoader(), new Class<?>[]{PaymentAttemptRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findForUpdate" -> Optional.ofNullable(storedAttempt);
                    case "save" -> { saves.add((PaymentAttempt) args[0]); yield args[0]; }
                    case "toString" -> "PaymentAttemptTestRepository";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        gateway = new RazorpayGatewayService(attempts, new ObjectMapper(), "rzp_test_unit", "unit-secret");
        var builder = RestClient.builder().baseUrl("https://api.razorpay.com/v1");
        server = MockRestServiceServer.bindTo(builder).build();
        ReflectionTestUtils.setField(gateway, "client", builder.build());
    }

    private PaymentAttempt attempt() {
        PaymentAttempt attempt = new PaymentAttempt();
        attempt.setGatewayOrderId("order_test");
        attempt.setCheckoutHash(gateway.checkoutHash(checkout(SIGNATURE), userId));
        attempt.setAmountPaise(47800);
        attempt.setCurrency("INR");
        attempt.setCreatedAt(Instant.now());
        storedAttempt = attempt;
        return attempt;
    }

    @Test void signatureBindsBothOrderAndPayment() {
        assertTrue(RazorpayGatewayService.validSignature("order_test", "pay_test", SIGNATURE, "unit-secret"));
        assertFalse(RazorpayGatewayService.validSignature("order_other", "pay_test", SIGNATURE, "unit-secret"));
        assertFalse(RazorpayGatewayService.validSignature("order_test", "pay_other", SIGNATURE, "unit-secret"));
        assertFalse(RazorpayGatewayService.validSignature("order_test", "pay_test", null, "unit-secret"));
        assertFalse(RazorpayGatewayService.validSignature("order_test", "pay_test", "00", "unit-secret"));
    }

    @Test void createsOrderWithAuthoritativePaiseAndPersistsBinding() {
        server.expect(requestTo("https://api.razorpay.com/v1/orders")).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"amount\":47800,\"currency\":\"INR\"}"))
                .andRespond(withSuccess("{\"id\":\"order_test\",\"amount\":47800,\"currency\":\"INR\"}", MediaType.APPLICATION_JSON));
        var result = gateway.create(checkout(null), userId, new BigDecimal("478.00"));
        assertEquals(47800, result.amount());
        assertEquals("order_test", result.orderId());
        assertEquals(1, saves.size());
        assertEquals(47800, saves.get(0).getAmountPaise());
        assertEquals(64, saves.get(0).getCheckoutHash().length());
        server.verify();
    }

    @Test void capturedMatchingPaymentCanBeConsumedAndRetriedWithoutAnotherCharge() {
        PaymentAttempt attempt = attempt();
        server.expect(requestTo("https://api.razorpay.com/v1/payments/pay_test"))
                .andRespond(withSuccess("{\"id\":\"pay_test\",\"order_id\":\"order_test\",\"amount\":47800,\"currency\":\"INR\",\"status\":\"captured\",\"captured\":true}", MediaType.APPLICATION_JSON));
        gateway.verifyAndConsume(checkout(SIGNATURE), userId, new BigDecimal("478.00"), "FF-123456");
        assertNotNull(attempt.getConsumedAt());
        assertEquals("FF-123456", gateway.completedOrder(checkout(SIGNATURE), userId));
        assertThrows(BadRequestException.class, () -> gateway.verifyAndConsume(checkout(SIGNATURE), userId, new BigDecimal("478.00"), "FF-duplicate"));
        server.verify();
    }

    @ParameterizedTest @ValueSource(strings = {
        "{\"id\":\"pay_test\",\"order_id\":\"order_test\",\"amount\":1,\"currency\":\"INR\",\"status\":\"captured\",\"captured\":true}",
        "{\"id\":\"pay_test\",\"order_id\":\"order_test\",\"amount\":47800,\"currency\":\"USD\",\"status\":\"captured\",\"captured\":true}",
        "{\"id\":\"pay_test\",\"order_id\":\"order_other\",\"amount\":47800,\"currency\":\"INR\",\"status\":\"captured\",\"captured\":true}",
        "{\"id\":\"pay_test\",\"order_id\":\"order_test\",\"amount\":47800,\"currency\":\"INR\",\"status\":\"authorized\",\"captured\":false}"
    })
    void rejectsIncorrectOrUncapturedProviderPayment(String response) {
        PaymentAttempt attempt = attempt();
        server.expect(requestTo("https://api.razorpay.com/v1/payments/pay_test"))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        assertThrows(BadRequestException.class, () -> gateway.verifyAndConsume(checkout(SIGNATURE), userId, new BigDecimal("478.00"), "FF-test"));
        assertNull(attempt.getConsumedAt());
        assertTrue(saves.isEmpty());
        server.verify();
    }

    @Test void rejectsForgedSignatureBeforeCallingProvider() {
        attempt();
        assertThrows(BadRequestException.class, () -> gateway.verifyAndConsume(checkout("0".repeat(64)), userId, new BigDecimal("478.00"), "FF-test"));
        server.verify();
    }

    @Test void rejectsCheckoutFromDifferentUserAndPriceChanges() {
        attempt();
        assertThrows(BadRequestException.class, () -> gateway.verifyAndConsume(checkout(SIGNATURE), UUID.randomUUID(), new BigDecimal("478.00"), "FF-test"));
        assertThrows(BadRequestException.class, () -> gateway.verifyAndConsume(checkout(SIGNATURE), userId, new BigDecimal("479.00"), "FF-test"));
        server.verify();
    }

    @Test void liveKeysAreNotAcceptedByLocalGateway() {
        var live = new RazorpayGatewayService(attempts, new ObjectMapper(), "rzp_live_not_real", "unit-secret");
        assertThrows(BadRequestException.class, () -> live.create(checkout(null), userId, new BigDecimal("478.00")));
        assertTrue(saves.isEmpty());
    }
}
