# Clairbox for Android: privacy policy

*Last updated: 7 December 2026.* [Version française](PRIVACY.fr.md)

Clairbox is a free and open source app (MIT licence) that sets up an Android TV, Google TV or Fire TV box from your
phone, over your home network. This policy covers the Clairbox Android app, in its Google Play edition and its full
edition. It is published by the Clairbox project, whose source code is at
<https://github.com/clairbox-tv/clairbox>: everything described here can be checked in that code.

## In short

- **No data is collected and no data is shared.** Nothing is sent to the Clairbox project or to anyone else.
- No account, no sign-in.
- No analytics, no crash reporting service, no advertising, no ads SDK, no tracking.
- The app only talks to the TV box you choose, on your local network.

## What stays on your phone

Clairbox keeps the following in its private storage on your phone. Other apps cannot read it, and it is excluded from
Android backups and from device-to-device transfers.

- **The phone's ADB key**: a key pair the app creates the first time, so that your box can recognise this phone (like
  a computer that uses `adb`). The private key is encrypted with AES-256-GCM under a key held by the Android Keystore
  of your phone, and never leaves the phone.
- **The journal of changes**: for each box you set up, what Clairbox changed (apps turned off, settings changed) and
  the previous value of each setting, so that you can undo everything later from History.
- **The list of your boxes**: the name the box gives itself, its address and port on your network, and an identifier
  read from the box (its Android ID, or a value derived from its serial number) used only to match a box with its
  journal.
- **Small settings**: whether you accepted the welcome notice, the version of the signed catalog in use, and the
  addresses of boxes whose network access still has to be closed.

The 6-digit pairing code you type for wireless debugging is used once, on the phone, and is not stored.

You can delete all of this at any time by uninstalling Clairbox, or with **Settings > Apps > Clairbox > Storage >
Clear storage** on your phone. To also remove the phone from your box, revoke its authorization in the box's Developer
options (**Revoke USB debugging authorizations**). Changes made on the box can be undone from History before that.

## What is sent, and where

- **From the phone, only to your box, on your local network.** Clairbox looks for boxes on your Wi-Fi by trying to
  connect to the debugging ports of the addresses of your local network. It then connects to the box you choose with
  Android's debugging protocol (ADB), with your permission on the TV. It sends the phone's ADB public key and commands
  from a closed list (read the model, the Android version, the free space and the list of installed apps, turn
  pre-installed apps off and on again, change and restore a few settings, open an app or a store page, close network
  access). What it reads from the box is used on the phone to show you the possible changes; only what is needed to
  undo them is kept, in the journal.
- **Nothing goes through the Internet from the phone.** The app has no server. The catalog of possible changes is
  part of the app and its signature is checked on the phone. The links on the About screen (source code, licences, this
  policy) open in your browser only when you tap them.
- **What the box itself does at your request.** When you choose an app, Clairbox opens its page in the box's own store
  (Google Play Store, or Amazon Appstore on Fire TV); you install it with the remote, under the account already used
  on the box. If you choose a Private DNS, the box sends its DNS queries to the provider you chose, and Clairbox has
  the box check that it still reaches the Internet (it resolves and pings `connectivitycheck.gstatic.com`). This
  traffic is the box's, under the policies of those services; Clairbox receives nothing from it.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | Android requires it for any network connection, including the ADB connection to your box on your local network. Clairbox does not connect to Internet servers. |
| `ACCESS_NETWORK_STATE` | To know whether the phone is on Wi-Fi (or Ethernet) and read its own local address, so that it searches only your local network. |
| `ACCESS_WIFI_STATE` | Wi-Fi state of the phone, for the same reason. Clairbox does not read the name of your Wi-Fi or nearby networks, and does not ask for your location. |

## Children

Clairbox is a tool for adults who set up their own TV box. It is not directed to children and collects no data from
anyone, children included.

## Security

The ADB key is encrypted on the phone (see above). Pairing and connections to boxes with wireless debugging use TLS.
At the end of each session Clairbox closes network access to the box, and offers to turn debugging off on the TV. To
report a security problem, use GitHub's private reporting: **Security > Report a vulnerability** on
<https://github.com/clairbox-tv/clairbox> (see [SECURITY.md](../SECURITY.md)).

## Changes to this policy

Changes are published in this file, with a new date at the top; its history is public in the repository. A change
that would collect or share data would first need a new version of the app and an updated Google Play data safety
section.

## Contact

Questions about this policy: open an issue at <https://github.com/clairbox-tv/clairbox/issues>, or use the contact
email shown on the app's Google Play page.
