# Security policy

Kiku talks to strangers on a peer-to-peer network and saves files they send, so security reports are taken seriously.

## Supported versions

Fixes go into the latest code on the `main` branch. Older versions don't receive security updates.

## Reporting a vulnerability

**Please don't open a public issue.** Report it privately through GitHub instead:

1. Go to the [Security tab](https://github.com/hannya-man/Kiku/security) of this repository.
2. Choose **Report a vulnerability**.

GitHub's guide to [privately reporting a vulnerability](https://docs.github.com/en/code-security/security-advisories/guidance-on-reporting-and-writing-information-about-vulnerabilities/privately-reporting-a-security-vulnerability) covers the details. Please include the affected version or commit, the steps to reproduce the problem, and what an attacker could achieve.

Kiku is a volunteer project, so response times vary. You'll get a reply as soon as the maintainer is able to, and you'll be credited in the fix unless you'd rather not be.

**Testing:** please use a local server rather than the real network, and don't test against other people's devices or accounts. [CONTRIBUTING.md](CONTRIBUTING.md#network-code) explains how to set one up.

## What's in scope

- Crashes, memory exhaustion or other misbehaviour caused by data from a peer or server
- Files being written outside the music folder, or non-audio files being kept
- Anything other than Kiku's own downloads being listed or sent while sharing is on, or anything at all while it's off
- Anything that makes Kiku connect to the person's own network or accept incoming connections
- Exposure of the network password or other private data on the device
- Data leaving the device beyond what the [privacy notice](docs/legal/PRIVACY.md) lists

Vulnerabilities in a dependency, such as Media3, should also be reported to that project.

## How Kiku protects people

- **No listening port.** All connections are outbound, so nothing on the internet can open a connection to the phone.
- **No connections to local addresses.** Kiku refuses to dial private, loopback, link-local or multicast addresses, so a malicious message can't point it at someone's router or devices.
- **Sharing is opt-in and narrow.** Nothing is shared until the person turns it on. Then only the files in Kiku's own downloads folder are listed, under a made-up folder name that reveals nothing about the phone. A requested path is only ever compared with that list, never opened. Uploads go one at a time, only on Wi-Fi, with a cap on how many each person can queue and how long one can take.
- **Limits on untrusted input.** Message sizes, list lengths, decompressed data and file sizes all have hard ceilings. Only search results may be large; anything else that claims to be is skipped without being read into memory.
- **Transfers must be agreed.** Only a transfer Kiku requested, from the person it requested it from, can write data, and it stops at the agreed size. An upload starts only from an offset inside the file.
- **Safe file handling.** Remote paths are reduced to a clean file name, so they can't escape the music folder. A download is only kept if its first bytes match an audio format and the platform's own decoder (Android's MediaExtractor, Apple's AVAudioFile) can read sound from it. A file that fails is deleted and Kiku asks someone else.
- **Protected password.** Kiku generates a random password for new accounts and encrypts it with a key held in the Android Keystore. App backups are turned off, so it doesn't leave the device in one.

## Known limitations

These are known and aren't vulnerabilities in themselves. Reports of ways to make them worse are still welcome.

- **The network protocol isn't encrypted.** Passwords and searches travel in plain text, and other people on the network can see your IP address. This is how the protocol works, and Kiku can't change it. It's why Kiku generates a unique password, and why you should never use a password from another service if you sign in with an existing account.
- **The audio check isn't a malware scan.** It confirms that a file is real audio, but a file can be real audio and still carry something else, and a bug in a phone's decoder could be exploited by a crafted file. Keep your phone's software up to date.
- **Sharing reveals what you downloaded.** While it's on, anyone on the network can see the names of the songs in Kiku's downloads folder, and your IP address, and the transfers aren't encrypted.
- **A release build made without Kiku's key is signed with the local debug key,** so that it can still be installed directly. Official APKs are signed with Kiku's own key; anyone publishing their own build should sign it with their own keystore.
