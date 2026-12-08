# Vela – Sri Lanka PDPA check

Checked on 8 December 2026 against Vela 4.69.1 (app, Android app, Supabase functions, privacy policy).
Law: Personal Data Protection Act, No. 9 of 2022 (PDPA).

This is a guide made by checking the code, **not legal advice**. Points marked *(confirm)* are ones I am not fully sure of and should be checked with the Data Protection Authority's own text or a lawyer.

---

## Summary

| | |
|---|---|
| Overall | **Good base, 6 things to fix before publishing** |
| Already done well | 10 |
| Must fix | 6 |
| Should fix | 5 |

Vela already does most of the hard parts right: bank messages stay on the phone, nothing is sold, there's a real "Delete my account" button, and there's a backup/export. What's missing is mostly paperwork and screens: who is responsible, consent at sign-up, an out-of-date privacy policy, and data going abroad (Supabase and Google Gemini).

---

## What personal data Vela has

| Data | Where it's kept | Leaves the phone? |
|---|---|---|
| Entries: income, expenses, accounts, budgets, bills, goals, debts, notes | Phone. If signed in, also Supabase | Only when signed in (sync) |
| Receipt photos | Phone. If signed in, Supabase "receipts" (private) | Only when signed in |
| Profile photo and name | Supabase "avatars" and "profiles" | Yes, when signed in |
| Email / Google login | Supabase Auth | Yes |
| Devices (device name, last seen, approval) | Supabase | Yes, when signed in |
| Bank SMS and bank app notifications | Phone only, encrypted (Android Keystore) until added or ignored | **No** |
| From bank messages: amount, date, reference, shop, last 4 digits, bank name | Saved in the entry, so synced if signed in | Only as part of the entry |
| Vela AI questions + money summary (totals, categories, budgets, recent entry names and amounts) | Sent through Vela's server to Google Gemini | **Yes, to Google (outside Sri Lanka)** |
| Exchange rates | Downloaded from open.er-api.com | No personal data sent |

No ads, no analytics, no tracking, no data selling. Confirmed in the code.

---

## Already done well

1. **Bank messages never leave the phone**, and are never sent to AI (also written in the policy).
2. **Only needed data is kept** from bank messages: OTPs, login alerts and promotions are dropped, and account numbers are cut to the last 4 digits.
3. **Waiting detections are encrypted** on the phone and left out of phone backups.
4. **Each tracking method can be switched off** (SMS and bank app separately), and detection records can be deleted.
5. **Delete my account** really deletes everything: records, settings, profile, receipts, avatar, login, and (through database links) devices and login requests.
6. **Export** exists: CSV spreadsheet and a full .json backup. This covers the "right to get a copy of your data".
7. **You can correct data**: every entry can be edited.
8. **Row-level security**: each user can only read their own rows.
9. **HTTPS, PIN and fingerprint lock.**
10. **A privacy policy exists** and is linked in Settings.

---

## Must fix before publishing

### 1. Name who is responsible, and give a real contact
The policy only says "open a GitHub issue". The PDPA expects a named **controller** (you, or your business) with a way to contact you, and a **Data Protection Officer** (it can be you) *(confirm the exact DPO rule for a one-person app)*. A GitHub issue is public, so people would have to post deletion requests in public.
**Fix:** add "Who we are" to the policy with your name or business name, a contact email used only for Vela, and "Data Protection Officer: [name], [email]".

### 2. Ask for consent at sign-up
Today you can create an account without seeing the privacy policy. The privacy link is only at the bottom of Settings.
**Fix:** on the sign-in screen add "By continuing you agree to the Privacy Policy" with a link, plus a clear yes before the first sync. Vela AI should also show a one-time notice before its first use: "Your question and a money summary are sent to Google Gemini."

### 3. Data going outside Sri Lanka
Synced data goes to Supabase, whose servers are in the region chosen when the project was made (please check: Supabase → Project Settings → General → Region). Vela AI data goes to Google in the USA. The PDPA limits sending personal data abroad unless certain conditions are met *(confirm which ones apply: adequacy, contract terms, or the person's consent)*.
**Fix:** name both services and their countries in the policy, and rely on the user's clear consent (point 2).

### 4. Vela AI runs on Gemini's free tier
On free, unpaid Gemini API use, Google's terms allow Google to use what is sent to improve its products, and people may review it *(confirm in Google's current Gemini API terms)*. For money data that's a real privacy risk, and the policy doesn't say it.
**Fix (pick one):** move the AI to the paid Gemini tier (data not used for training), or say this plainly in the AI notice and policy. Also cut the summary to the minimum, for example totals and categories without shop names.

### 5. The privacy policy is out of date (last updated 16 November 2026)
Missing or wrong now:
- It says "Add confident ones automatically". The setting is now **"Add clear ones automatically"**, and since 4.69.0 it records **in the background** and shows Vela's own notification.
- Own-account transfer detection and the Rs. 25 bank fee entry.
- Device approval data (device names, last seen).
- Profile photo is in a **public** storage bucket (see should-fix 1).
- Vela Premium: when real payments come, say who handles them (Google Play) and that Vela never sees card numbers.
- Children: the policy says "under 13". Under the PDPA a child is **under 18**, and processing a child's data needs a parent's consent *(confirm)*.
- Your rights under the PDPA aren't listed (see 6).

### 6. List people's rights, and how long you take to answer
The PDPA gives people the right to: see their data, correct it, have it deleted, withdraw consent, and ask for a review of automatic decisions. Requests must be answered within a time limit *(confirm: I believe 21 working days)*.
**Fix:** add a "Your rights" section to the policy saying how to use each right in the app (Export, Edit, Delete my account, turn off tracking) and by email.

---

## Should fix

1. **Profile photos are public.** The "avatars" bucket allows anyone with the link to see the photo. Make it private and use short-lived signed links, as receipts already do.
2. **Automatic recording is a kind of automatic decision.** It's already optional and off by default. Keep it that way, and let the "Expense recorded" notification lead straight to Undo or Edit.
3. **Keep a breach plan.** If data leaks (for example a Supabase key), the PDPA expects you to tell the Data Protection Authority and, where needed, the users *(confirm the time limit)*. Write one page: who checks, how to rotate keys, who to tell.
4. **Keep a simple record of processing**: the "What personal data Vela has" table above is a good start. Keep it with the project and update it when features change.
5. **Delete old data from inactive accounts**, or say in the policy that data is kept until the user deletes it.

---

## Suggested order

1. Policy update (points 1, 3, 5, 6): text only, quick.
2. Consent on sign-in and the AI notice (point 2): small app change.
3. Decide on the Gemini tier (point 4).
4. Private avatars (should-fix 1).
5. Have a Sri Lankan lawyer read the final policy before publishing on Play.
