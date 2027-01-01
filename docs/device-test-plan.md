# v2.0.5 Android Device Test Plan

**Status:** Not yet run. Record results on the release build before marking any scenario passed.

## Setup and privacy

- Install the signed v2.0.5 APK over the previous release when available; confirm the app opens and existing local data remains.
- Record device model, Android version, app version, and whether this is an upgrade or clean install.
- Use screenshots already on the test device. Do not copy screenshots, OCR text, transaction amounts, UPI references, account digits, or other personal values into this report or logs.
- For each case, record **Pass**, **Fail**, or **Not run**, plus a short note that contains no personal transaction data.

## Home and queue

| ID | Steps | Expected result | Result |
|---|---|---|---|
| H1 | Open Home with no pending shares. | No empty queue/review section is shown; balances and month summary render. | Not run |
| H2 | Share an image, then quickly share the same image again. | One pending/review item remains for that image; no stacked duplicate item appears. | Not run |
| H3 | Share a screenshot that cannot be read, wait for the processing timeout. | The item ends as Failed, keeps its screenshot, and offers Retry and Dismiss. It does not remain Processing. | Not run |
| H4 | Retry a Failed item. | The same item returns to processing; it is not duplicated, and a replacement timeout is scheduled. | Not run |
| H5 | Dismiss a Failed or Needs review item. | Its queue row disappears and its private screenshot is deleted. | Not run |
| H6 | Complete a manual save from Needs review. | The review card disappears from Home after save; the saved transaction is available in Transactions. | Not run |
| H7 | Inspect the unified review area with a Needs review screenshot. | One counted Needs review group is shown; only missing/doubtful fields are emphasized. | Not run |

## PhonePe and Google Pay PaddleOCR

Run each case once with a real PhonePe screenshot and once with a real Google Pay screenshot. The user/device owner supplies the screenshots; do not commit or attach them.

| ID | Steps | Expected result | Result |
|---|---|---|---|
| O1 | Open Diagnostics and process the PhonePe screenshot. | Engine is Paddle Lite / PP-OCRv3 slim; image dimensions, text-found state, line count, error stage, and error class are shown. No recognized raw text or personal values are displayed. | Not run |
| O2 | Repeat O1 using the Google Pay screenshot. | Same Paddle-only and redacted Diagnostics behavior. | Not run |
| O3 | Share each screenshot through the app's normal share flow. | PaddleOCR is the only OCR engine used; one clear terminal outcome is displayed: Saved, Needs review, Duplicate, or Failed. | Not run |
| O4 | Share a new image whose transaction reference is already saved. | The share is marked Already added/Duplicate and links to the existing transaction; it is not saved twice. | Not run |
| O5 | Share an image with a masked line containing the same digits as a currency amount row (synthetic ₹71 case, if a fixture is available). | It is not auto-saved; it goes to Needs review. | Not run |
| O6 | Manually save an item from Needs review, then share its screenshot again. | The review item is removed after save; the later share is recognized as a duplicate when the reference is present. | Not run |

## Transactions and adjacent screens

| ID | Steps | Expected result | Result |
|---|---|---|---|
| T1 | Open Transactions after a successful save; open the linked transaction from Already added. | The transaction list and detail screen load; the duplicate link opens the existing transaction. | Not run |
| C1 | Open Categories and inspect category list/detail interactions. | Lists and category details render and remain interactive. | Not run |
| A1 | Open Accounts and inspect balances/account details. | Account list and balances render consistently with Home. | Not run |
| G1 | Open Goals and inspect the list/detail flow. | Goal list and existing interactions render without regressions. | Not run |
| S1 | Open Settings and exercise existing settings controls. | Settings render and values persist after leaving and returning. | Not run |
| U1 | Use the existing update-check action. | Update check follows the existing behavior; this release does not change update logic. | Not run |

## Release evidence

- Verify the installed package reports version **2.0.5** and version code **1003 or greater**.
- Verify the APK signature with Android SDK `apksigner verify --print-certs`.
- Confirm the GitHub v2.0.5 Release contains the signed `app-release.apk` attachment.
- Record any failures with screen name and non-sensitive reproduction steps only.
