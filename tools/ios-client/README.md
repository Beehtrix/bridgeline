# iPhone native apps: route through Bridgeline with sing-box

Safari and most websites work with the iPhone's ordinary Wi-Fi proxy setting (`proxy.pac`, the manual
proxy, or `proxy.mobileconfig`; see "Using it" in the main README). Some native apps don't fully honor
that setting. In testing, the TradingView app showed charts but its watchlist stayed empty, and IBKR
didn't connect (issue #11).

This guide routes **all** of the iPhone's TCP traffic into Bridgeline instead. It uses
[sing-box](https://sing-box.sagernet.org/clients/apple/), a free open-source app that creates a local
VPN on the iPhone. That VPN doesn't go to any outside server: it sends each connection to Bridgeline's
normal proxy over Wi-Fi Direct. Nothing changes on the Android host.

```
iPhone app → sing-box local VPN (on the iPhone) → HTTP CONNECT to Bridgeline over Wi-Fi Direct → Android cellular
```

**Status: tested once, user-reported.** On an iPhone 16e (2026-11-25), Safari, the native TradingView
watchlist, and IBKR all worked, and the watchlist kept updating after a short (about 2-3 minute) screen
lock. Trade execution, long sessions, longer sleep, and network changes have **not** been tested. Please
report results, good or bad, on issue #11.

## What you need

- Bridgeline sharing over Wi-Fi Direct on the Android host, with cellular data on.
- The iPhone joined to the host's `DIRECT-xy-…` network.
- **sing-box** on the iPhone. The App Store listing is linked from the official
  [Apple client page](https://sing-box.sagernet.org/clients/apple/) (named **sing-box MT** in some App
  Store regions). Install it while the iPhone still has Internet access.
- The profile [`bridgeline-sing-box.json`](bridgeline-sing-box.json) from this folder, saved in the
  iPhone's **Files** app. See "Get the profile onto the iPhone" below.

## Get the profile onto the iPhone

The easiest way is to download it in Safari on the iPhone. This works while the iPhone is on Bridgeline
with its normal Wi-Fi proxy setting (Safari already works that way), or on any other Internet
connection:

1. On the iPhone, open this guide in Safari, then **tap and hold** this link and choose **Download
   Linked File**:
   [bridgeline-sing-box.json](https://raw.githubusercontent.com/Mahtab-Labs-AI/bridgeline/main/tools/ios-client/bridgeline-sing-box.json)
2. The file is saved to **Files → Downloads** (or wherever Safari's download location is set, under
   Settings → Apps → Safari → Downloads).

If Safari opens the file as text instead, tap the **Share** button and choose **Save to Files**.

Other ways: AirDrop the file from a Mac, or save it to iCloud Drive from a computer.

## One-time setup

1. **Check the host address.** The profile assumes Bridgeline's defaults: group owner `192.168.49.1`,
   port `8080`. If you changed the port in Bridgeline's Settings, edit the profile before importing
   (easiest on a computer, then transfer it):
   set `outbounds[0].server_port` to your port. (If the address isn't `192.168.49.1`, change
   `outbounds[0].server` **and** the `route_exclude_address` entry to match.)
2. **Install the iPhone VPN component.** Open sing-box → **Dashboard**. If it only shows **Install
   Network Extension**, tap it and allow iOS to add a VPN configuration (enter the passcode if asked).
3. **Import the profile.** On the Dashboard's **Profile** card, tap **+** → **Import from File** →
   **Browse**, choose `bridgeline-sing-box.json` (in **Downloads** if you used the link above), and
   finish creating the profile. Select it.
4. Leave **Include All Networks** off.

Labels can differ slightly between sing-box versions.

## Each time you use it

1. On the host, start sharing in Bridgeline.
2. On the iPhone, join the `DIRECT-xy-…` network.
3. Turn the iPhone's Wi-Fi proxy **off**: Settings → Wi-Fi → (i) next to the network → **Configure
   Proxy** → **Off**. sing-box sends traffic to the proxy itself; leaving the Wi-Fi proxy on as well
   isn't needed.
4. **Code mode only** ("Require a code for each device" in Bridgeline's Settings): open this iPhone's
   invite link in Safari once, so Bridgeline admits it. Open mode (the default) needs nothing extra.
   *(Code mode with sing-box hasn't been tested yet. Admission is by device address, so it is expected
   to work.)*
5. In sing-box, start the profile and accept the VPN prompt.
6. Force-close and reopen the app you want to use (TradingView, IBKR, …) so it reconnects through the
   tunnel.

**Stop sing-box when you leave the Bridgeline network.** The profile deliberately has no direct-Internet
fallback, so while it's running away from Bridgeline the iPhone has no Internet.

Tip for a first test: if the iPhone has its own cellular data, turn it off while testing so you know the
traffic really goes through Bridgeline.

## What the profile does

- Sends all public TCP connections (any port, not just web) to Bridgeline's HTTP proxy as `CONNECT`
  requests. This is what makes ports like IBKR's 4000/4001 work.
- Takes over DNS and sends it as **DNS-over-HTTPS to Cloudflare** (`1.1.1.1`, `cloudflare-dns.com`)
  through the same proxy. To use a different DoH provider, change the `dns.servers[0]` entry.
- Blocks other UDP and ICMP. Voice/video calls, games, and anything else that needs UDP won't work,
  same as with Bridgeline's normal proxy setup.
- Blocks connections to private and local addresses through the tunnel.
- Keeps sing-box's own logging off.

## Undo

Stop the profile in sing-box. If you want the normal setup back, set the Wi-Fi network's **Configure
Proxy** back to what it was before (Automatic with the `proxy.pac` URL, or Manual). You can delete the
profile and the sing-box app at any time. Nothing was installed on the host and no certificates were
added.

## Troubleshooting

- **No Internet at all once sing-box is on.** Check that sharing is running on the host and the iPhone
  is still on the `DIRECT-xy-…` network. Check that the profile's `server_port` matches Bridgeline's
  port. In code mode, open the invite link again.
- **Safari works but an app doesn't.** Force-close and reopen the app after starting sing-box. If it
  still fails, turn on **Verbose logging (troubleshooting)** in Bridgeline's Settings, reproduce, export
  the Diagnostics log, and attach it to issue #11.
- **Android or iPad clients.** Not tested yet. sing-box also has Android and iPad apps and the same
  profile may work there; reports are welcome on issue #11.
