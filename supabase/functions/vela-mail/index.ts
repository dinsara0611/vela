// Vela: the emails Vela sends itself (welcome, Premium). Sign-in codes are sent by Supabase Auth instead.
// Called by a signed-in user from the app with {"kind":"welcome"} or {"kind":"premium","plan":"year"|"month"}.
// It only ever writes to that user's own email address (taken from their access token, never from the request),
// and each kind is sent once (welcome) or at most once a day (premium), recorded in the user's app_metadata.
//
// Needs these Edge Function secrets (Supabase -> Edge Functions -> Secrets):
//   RESEND_API_KEY  your Resend API key (Sending access)
//   MAIL_FROM       optional, e.g. "Vela <hello@your-domain.com>" once your domain is verified in Resend
//                   (default "Vela <onboarding@resend.dev>", which Resend only delivers to your own address)
//
// Deploy:  npx supabase functions deploy vela-mail --project-ref <your project ref>
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};
const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { ...cors, "Content-Type": "application/json" } });

const APP_URL = "https://dinsara0611.github.io/vela/app/";
const ICON = "https://dinsara0611.github.io/vela/icon-192.png";
const esc = (s: string) => s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]!));

// The same look as the sign-in code email (supabase/email-templates/magic-link.html): violet header with the
// Vela icon, white card, one button. Tables and inline styles so Gmail, Outlook and phone mail apps agree.
function layout(o: { preheader: string; title: string; intro: string; body: string; button: string; foot: string }) {
  const font = "-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif";
  return `<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><meta name="color-scheme" content="light"><title>${esc(o.title)}</title></head>
<body style="margin:0;padding:0;background:#f3f1f8;">
<div style="display:none;max-height:0;overflow:hidden;opacity:0;">${esc(o.preheader)}</div>
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="background:#f3f1f8;padding:32px 12px;"><tr><td align="center">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="max-width:480px;background:#ffffff;border-radius:24px;overflow:hidden;font-family:${font};color:#1d1730;">
<tr><td style="background:#6200ee;background-image:linear-gradient(135deg,#7c3aed 0%,#6200ee 55%,#4c1d95 100%);padding:28px 32px;">
<table role="presentation" cellpadding="0" cellspacing="0"><tr>
<td style="vertical-align:middle;"><img src="${ICON}" width="40" height="40" alt="" style="display:block;border-radius:12px;"></td>
<td style="vertical-align:middle;padding-left:12px;font-size:22px;font-weight:700;color:#ffffff;letter-spacing:-0.3px;">Vela</td>
</tr></table></td></tr>
<tr><td style="padding:32px 32px 8px;">
<h1 style="margin:0 0 10px;font-size:22px;line-height:1.3;font-weight:700;color:#1d1730;">${esc(o.title)}</h1>
<p style="margin:0;font-size:15px;line-height:1.6;color:#4b4560;">${o.intro}</p>
</td></tr>
<tr><td style="padding:18px 32px 4px;">${o.body}</td></tr>
<tr><td align="center" style="padding:18px 32px 8px;">
<a href="${APP_URL}" style="display:inline-block;padding:14px 30px;border-radius:999px;background:#6200ee;color:#ffffff;font-size:15px;font-weight:600;text-decoration:none;">${esc(o.button)}</a>
</td></tr>
<tr><td style="padding:26px 32px 30px;"><table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="border-top:1px solid #ece8f4;"><tr>
<td style="padding-top:18px;font-size:13px;line-height:1.6;color:#7a7490;">${o.foot}</td>
</tr></table></td></tr>
</table>
<p style="margin:18px 0 0;font-family:${font};font-size:12px;color:#9a94ad;">Vela · your money, in one place</p>
</td></tr></table></body></html>`;
}

// A short list with violet ticks.
const list = (items: string[]) =>
  `<table role="presentation" width="100%" cellpadding="0" cellspacing="0">${items.map((t) =>
    `<tr><td width="28" style="vertical-align:top;padding:7px 0;"><div style="width:20px;height:20px;border-radius:10px;background:#f3ecff;color:#6200ee;font-size:13px;font-weight:700;line-height:20px;text-align:center;">&#10003;</div></td>` +
    `<td style="padding:7px 0;font-size:15px;line-height:1.5;color:#1d1730;">${t}</td></tr>`).join("")}</table>`;

function welcome(name: string) {
  const hi = name ? `Welcome to Vela, ${esc(name)}` : "Welcome to Vela";
  return {
    subject: "Welcome to Vela",
    text: `${hi}\n\nYour account is ready. Vela shows what came in, what went out and what's left each month.\n\n- Add a payment with the + button\n- Let Vela read your bank SMS (Android) so payments add themselves\n- Set a monthly budget and see how you're doing\n\nOpen Vela: ${APP_URL}\n\nYour entries are saved to your account, so they're there on every phone and computer you sign in on.`,
    html: layout({
      preheader: "Your account is ready. Here's how to get started.",
      title: hi,
      intro: "Your account is ready. Vela shows what came in, what went out and what's left, every month.",
      body: list([
        "<b>Add a payment</b> with the + button. It takes a few seconds.",
        "<b>Let Vela read your bank SMS</b> on Android, and payments add themselves.",
        "<b>Set a monthly budget</b> and see at a glance how you're doing.",
      ]),
      button: "Open Vela",
      foot: "Your entries are saved to your account, so they're there on every phone and computer you sign in on.<br>Didn't make a Vela account? You can ignore this email.",
    }),
  };
}

function premium(name: string, plan: string) {
  const yearly = plan === "year";
  return {
    subject: "Vela Premium is on",
    text: `Vela Premium is on${name ? `, ${name}` : ""}\n\nYour ${yearly ? "yearly" : "monthly"} Premium demo is on for 7 days. No money was taken.\n\n- Automatic bank tracking from SMS and bank app alerts\n- Vela AI: ask about your money in plain words\n- Monthly PDF report and spreadsheet export\n- Sync and daily backup on every phone\n\nOpen Vela: ${APP_URL}`,
    html: layout({
      preheader: "Your 7-day Premium demo is on. No money was taken.",
      title: name ? `Premium is on, ${esc(name)}` : "Vela Premium is on",
      intro: `Your <b>${yearly ? "yearly" : "monthly"}</b> Premium demo is on for 7 days. <b>No money was taken.</b>`,
      body: list([
        "<b>Automatic bank tracking</b> from SMS and bank app alerts.",
        "<b>Vela AI</b>: ask about your money in plain words.",
        "<b>Reports</b>: a monthly PDF and a spreadsheet export.",
        "<b>Sync and daily backup</b>, the same money on every phone.",
      ]),
      button: "Open Vela",
      foot: "You can turn the demo off any time in Vela → Settings → Vela Premium.<br>Didn't turn this on? Open Vela and check Settings.",
    }),
  };
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);

  const url = Deno.env.get("SUPABASE_URL");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  const resendKey = Deno.env.get("RESEND_API_KEY");
  if (!url || !serviceKey) return json({ error: "not_configured" }, 500);
  if (!resendKey) return json({ error: "mail_not_configured" }, 503);
  const from = Deno.env.get("MAIL_FROM") || "Vela <onboarding@resend.dev>";

  const token = (req.headers.get("Authorization") || "").replace(/^Bearer\s+/i, "");
  if (!token) return json({ error: "not_signed_in" }, 401);
  const admin = createClient(url, serviceKey, { auth: { persistSession: false } });
  const { data: who, error: whoErr } = await admin.auth.getUser(token);
  const user = who?.user;
  if (whoErr || !user || !user.email) return json({ error: "not_signed_in" }, 401);

  let body: { kind?: string; plan?: string } = {};
  try { body = await req.json(); } catch { /* empty body */ }
  const kind = body.kind === "premium" ? "premium" : body.kind === "welcome" ? "welcome" : "";
  if (!kind) return json({ error: "bad_kind" }, 400);

  // Once only for welcome, at most once a day for premium.
  const sent = (user.app_metadata?.vela_mail || {}) as Record<string, number>;
  const last = Number(sent[kind] || 0);
  if (kind === "welcome" && last) return json({ sent: false, reason: "already_sent" });
  if (kind === "premium" && Date.now() - last < 24 * 3600 * 1000) return json({ sent: false, reason: "too_soon" });

  const meta = user.user_metadata || {};
  const name = String(meta.full_name || meta.name || "").trim().split(/\s+/)[0].slice(0, 40);
  const mail = kind === "welcome" ? welcome(name) : premium(name, String(body.plan || "month"));

  const r = await fetch("https://api.resend.com/emails", {
    method: "POST",
    headers: { Authorization: `Bearer ${resendKey}`, "Content-Type": "application/json" },
    body: JSON.stringify({
      from,
      to: [user.email],
      subject: mail.subject,
      html: mail.html,
      text: mail.text, // a plain-text part too: mail apps trust it more, and it reads well everywhere
    }),
  });
  if (!r.ok) {
    const detail = await r.text().catch(() => "");
    return json({ error: "send_failed", status: r.status, detail: detail.slice(0, 200) }, 502);
  }
  await admin.auth.admin.updateUserById(user.id, { app_metadata: { ...user.app_metadata, vela_mail: { ...sent, [kind]: Date.now() } } });
  return json({ sent: true });
});
