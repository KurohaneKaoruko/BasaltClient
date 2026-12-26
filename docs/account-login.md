# Basalt account login

Use **Accounts** to choose the character you play. The **Basalt accounts** button on the title, server-list, and pause screens also opens account and session management. The account catalogue is shared with **AI player → Sessions**, where you can add and connect a background character.

## Account sources

The current launcher account is listed automatically. Choose **Microsoft sign-in** to authorize with the system browser. The first use creates a local encrypted account vault; choose a password of at least 12 characters. The password is used to derive an AES-GCM key, is never written to disk, and must be entered again after restarting the game. Refresh credentials are encrypted in `basalt/accounts.vault`; the Microsoft Client ID is stored separately in `basalt/account-auth.json`.

Register a public client app in Microsoft Entra for personal Microsoft accounts, enable the mobile/desktop platform and `http://localhost` redirect, and copy its **Application (client) ID** into the Basalt sign-in form. Do not create a client secret or reuse another launcher's Client ID. The app registration must also be accepted by Xbox Live and Minecraft Services; Entra registration alone may not grant that service access. Basalt uses an authorization code with PKCE, checks the loopback `state`, exchanges through Xbox Live/XSTS, and verifies the Minecraft Java profile. Refresh tokens are renewed and re-encrypted when the account is next used.

You can also add an offline name for offline-mode servers, or use the advanced option to import a temporary Minecraft Services access token. Imported tokens are validated online, held in memory only, and must be imported again after restarting the game. Never share an access token.

At the title screen or multiplayer server list, select a login-capable account and choose **Start the game with this account**. Then join a server normally. This changes the in-memory Minecraft identity for this game process; the next launcher start uses the launcher's configured account again. The action is unavailable while a world, pending connection, or managed session is active, and when the account list was opened from another screen.

After joining a multiplayer server, choose **Join & switch** in **Accounts** to play as another account. The switch happens once the new character is ready. Your previous character stays online. Use **Switch account** to return to it instantly. If the server refuses the new login, your current character stays under your control and the reason appears on the Accounts page.

For an AI player, use **AI player → Sessions → Add background account**. Add a new identity or choose an existing one in the background account list, then click **Connect & start AI**. You can close the panel and keep playing during login. The session shows its progress, any rejection and the option to retry. Use **Give to AI** or **Open AI** for a character already online in the background. Selecting the same account reuses its session and task history.

Background accounts must be in Survival mode to perform AI actions. Bringing an AI-controlled account to the foreground pauses its AI session. Up to three accounts can connect to the same multiplayer server, including the manual character. Add accounts one at a time and wait for each login to finish. Modded handshakes are supported; accounts must share identical registry mappings and tags. Matching mappings are reused without remapping the foreground world, while a conflicting background login is rejected. Server resource packs are unavailable with multiple accounts.

Offline names are available only on servers that permit offline-mode identities. Temporary access tokens are not refreshable by Basalt and are not persisted. The vault key stays in memory while the game is running and is cleared when the game exits.
