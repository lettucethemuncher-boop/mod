# Chat Bal (Fabric 1.21.11, DonutSMP)

Shows a balance tag next to player names in chat: `Steve [$105K]: hi`

## Build
1. Install Java 21 (JDK).
2. Open a terminal in this folder.
3. Windows: `gradlew.bat build`   Mac/Linux: `./gradlew build`
4. Take `build/libs/chat-bal-1.0.0.jar` (not the `-sources` one).
5. Put it in `.minecraft/mods` with Fabric API, using Fabric Loader.

## Use
- `[$?]` means no balance yet. Click it to run `/bal <name>`. Their later messages show the amount.
- `/chatbal auto` looks balances up by itself, at most one every 10 seconds, and hides the replies.
  It is OFF by default and resets each launch. DonutSMP's rules ban repeated automated
  commands (https://rules.donutsmp.net), so using it can get you banned.
- `/chatbal debug` writes incoming chat lines to `logs/latest.log`. Turn it on if tags don't appear.

Balances are remembered for 10 minutes. The mod only acts on servers whose address contains "donutsmp".
