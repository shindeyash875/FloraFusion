package com.florafusion.dto.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record CreateOrderRequest(
    @NotEmpty(message = "Order must contain at least one item")
    @Valid
    List<OrderItemRequest> items,

    @NotNull(message = "Shipping address is required")
    @Valid
    ShippingAddressDto shippingAddress,

    @NotBlank(message = "Payment method is required")
    String paymentMethod,

    String couponCode,

    String guestEmail,

    String idempotencyKey,

    String paymentReference,
    String razorpayOrderId,
    String razorpaySignature,
    String deliveryMethod
) {
    public CreateOrderRequest(List<OrderItemRequest> items, ShippingAddressDto shippingAddress,
                              String paymentMethod, String couponCode, String guestEmail,
                              String idempotencyKey, String paymentReference) {
        this(items, shippingAddress, paymentMethod, couponCode, guestEmail,
                idempotencyKey, paymentReference, null, null, "Standard");
    }
}
