# Reporting a security problem

xer holds a terminal on your own machines, so a flaw in it can matter. If you find one, please
don't open a public issue. Report it privately through GitHub's
[private vulnerability reporting](https://github.com/bradhjjo/xer/security/advisories/new).

Say what you found, which version it is in, and how to reproduce it. You'll hear back within a week.
Fixes ship in the next release, on GitHub and Google Play alike, and the advisory credits you unless
you'd rather it didn't.

A problem in Rex itself, the server, belongs with [Superlogical](https://www.superlogical.com).

## Chat feed access

The feed's Unix socket accepts only connections from the desktop user running it, including Rex
tunnels on behalf of paired clients. Pair only clients you trust with terminal and chat access.
New installs open no TCP port. If you keep the optional legacy Tailscale Serve setup, keep it
private: each allowed login can read every resolvable pane, and local processes can supply their
own headers to the loopback listener. See the [desktop guide](desktop/chatfeed/README.md#older-setups)
for how to turn that route off.
