import { NextResponse } from "next/server";
import {
  buildVerificationEmailHtml,
  buildWelcomeEmailHtml,
  buildPasswordResetEmailHtml,
  buildOrderConfirmationEmailHtml,
} from "@/lib/email-templates";

export async function POST(req: Request) {
  try {
    const body = await req.json();
    const { type, to, name, code, url, order, subject: customSubject, html: customHtml } = body;

    if (!to) {
      return NextResponse.json({ error: "Recipient email is required" }, { status: 400 });
    }

    let subject = customSubject;
    let html = customHtml;

    const frontendUrl = process.env.NEXT_PUBLIC_SITE_URL || "https://flura-fusion.vercel.app";

    switch (type) {
      case "verification":
        subject = "Verify your email — Flora Fusion 🌿";
        html = buildVerificationEmailHtml(
          name || "Plant Lover",
          code || "123456",
          url || `${frontendUrl}/verify-email?code=${code}&email=${encodeURIComponent(to)}`
        );
        break;

      case "welcome":
        subject = "Welcome to Flora Fusion! 🍃";
        html = buildWelcomeEmailHtml(name || "Plant Lover", url || `${frontendUrl}/plants`);
        break;

      case "reset":
        subject = "Reset your password — Flora Fusion 🔐";
        html = buildPasswordResetEmailHtml(
          name || "Customer",
          code || "123456",
          url || `${frontendUrl}/reset-password?token=${code}&email=${encodeURIComponent(to)}`
        );
        break;

      case "order":
        subject = `Order Confirmed: ${order?.id || "FF-Order"} 🌿 Flora Fusion`;
        html = buildOrderConfirmationEmailHtml(
          order || {},
          name || order?.shippingAddress?.fullName || "Customer",
          url || `${frontendUrl}/account/orders`
        );
        break;
    }

    if (!subject || !html) {
      return NextResponse.json({ error: "Missing subject or HTML content" }, { status: 400 });
    }

    const cleanTo = (to || "").trim().toLowerCase();
    const brevoKey = process.env.BREVO_API_KEY;
    const apiKey = process.env.RESEND_API_KEY;
    const fromAddress = process.env.EMAIL_FROM || "Flora Fusion <onboarding@resend.dev>";

    // 1. Primary Production Provider: Brevo REST API v3
    if (brevoKey && !brevoKey.includes("placeholder") && !brevoKey.startsWith("your_")) {
      try {
        const senderEmail = process.env.BREVO_SENDER_EMAIL || process.env.EMAIL_FROM || "noreply@florafusion.com";
        const senderName = process.env.BREVO_SENDER_NAME || "Flora Fusion";

        const cleanSenderEmail = senderEmail.includes("<") && senderEmail.includes(">")
          ? senderEmail.substring(senderEmail.indexOf("<") + 1, senderEmail.indexOf(">")).trim()
          : senderEmail.trim();

        const brevoRes = await fetch("https://api.brevo.com/v3/smtp/email", {
          method: "POST",
          headers: {
            "Content-Type": "application/json",
            Accept: "application/json",
            "api-key": brevoKey.trim(),
          },
          body: JSON.stringify({
            sender: { name: senderName, email: cleanSenderEmail },
            to: [{ email: cleanTo, name: name || "Customer" }],
            subject,
            htmlContent: html,
          }),
        });

        const brevoData = await brevoRes.json().catch(() => ({}));
        if (brevoRes.ok) {
          console.log(`[Brevo Vercel] Successfully dispatched email to ${cleanTo}, Message ID: ${brevoData.messageId}`);
          return NextResponse.json({
            success: true,
            provider: "brevo",
            id: brevoData.messageId,
          });
        }

        console.warn(`[Brevo Vercel] Brevo API error (${brevoRes.status}):`, brevoData, "Attempting fallback to Resend...");
      } catch (brevoErr) {
        console.error("[Brevo Vercel] Exception during Brevo dispatch:", brevoErr);
      }
    }

    // 2. Preserved Fallback Provider: Resend REST API
    if (!apiKey) {
      console.warn(`[Email Vercel] Neither Brevo nor Resend API keys are configured. Cannot dispatch email to: ${cleanTo}`);
      return NextResponse.json({
        success: false,
        error: "Email provider not configured. Please configure BREVO_API_KEY or RESEND_API_KEY.",
      }, { status: 503 });
    }

    // Call Resend REST API
    const resendRes = await fetch("https://api.resend.com/emails", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${apiKey.trim()}`,
      },
      body: JSON.stringify({
        from: fromAddress,
        to: [cleanTo],
        subject,
        html,
      }),
    });

    const resendData = await resendRes.json().catch(() => ({}));

    if (!resendRes.ok) {
      console.error(`[Resend Vercel] Error from Resend API (${resendRes.status}):`, resendData);
      return NextResponse.json(
        {
          success: false,
          error: resendData.message || "Failed to dispatch email via Resend",
        },
        { status: resendRes.status }
      );
    }

    console.log(`[Resend Vercel] Successfully dispatched email to ${cleanTo}, Resend ID: ${resendData.id}`);
    return NextResponse.json({
      success: true,
      id: resendData.id,
    });
  } catch (error: any) {
    console.error("[Resend Vercel] Internal error:", error);
    return NextResponse.json(
      { success: false, error: error.message || "Internal server error" },
      { status: 500 }
    );
  }
}
