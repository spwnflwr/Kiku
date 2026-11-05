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
- Anything that makes Kiku connect to the person's own network or accept incoming connections
- Exposure of the network password or other private data on the device
- Data leaving the device beyond what the README's [What leaves your device](README.md#what-leaves-your-device) section lists

Vulnerabilities in a dependency, such as Media3, should also be reported to that project.

## How Kiku protects people

- **No listening port.** All connections are outbound, so nothing on the internet can open a connection to the phone.
- **No connections to local addresses.** Kiku refuses to dial private, loopback, link-local or multicast addresses, so a malicious message can't point it at someone's router or devices.
- **Download-only.** Nothing on the phone is ever shared.
- **Limits on untrusted input.** Message sizes, list lengths, decompressed data and file sizes all have hard ceilings.
- **Transfers must be agreed.** Only a transfer Kiku requested, from the person it requested it from, can write data, and it stops at the agreed size.
- **Safe file handling.** Remote paths are reduced to a clean file name, so they can't escape the music folder. A download is only kept if its first bytes match an audio format.
- **Protected password.** Kiku generates a random password for new accounts and encrypts it with a key held in the Android Keystore. App backups are turned off, so it doesn't leave the device in one.

## Known limitations

These are known and aren't vulnerabilities in themselves. Reports of ways to make them worse are still welcome.

- **The network protocol isn't encrypted.** Passwords and searches travel in plain text, and other people on the network can see your IP address. This is how the protocol works, and Kiku can't change it. It's why Kiku generates a unique password, and why you should never use a password from another service if you sign in with an existing account.
- **The audio check isn't a malware scan.** It confirms that a file looks like audio. Decoding it is left to Android and Media3.
- **The default release build is signed with the local debug key,** so that it can be installed directly. Anyone publishing Kiku should sign with their own keystore.
