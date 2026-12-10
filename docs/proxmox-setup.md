# Connect ProxDash to Proxmox VE

Use a dedicated account and the least privilege that supports the screens and actions you want. These steps follow the [Proxmox administration guide](https://pve.proxmox.com/pve-docs/pve-admin-guide.pdf); verify ACL paths against your Proxmox version.

## Create a user and token

1. Open **Datacenter → Permissions → Users** and create a dedicated user in the realm you use, such as `YOUR_USER@pve`.
2. Open **Datacenter → Permissions → API Tokens**, select that user and create a token. Its name should start with a letter and contain no spaces. ProxDash expects the full token ID, for example `YOUR_USER@pve!YOUR_TOKEN_NAME`, plus the secret shown once by Proxmox.
3. Decide whether **Privilege Separation** is needed. With it **unticked**, the token inherits the user's ACLs. With it **ticked**, assign ACLs under **Datacenter → Permissions** to the token too; a separated token cannot gain rights its user lacks.
4. Start with read-only permissions. Add power permissions only for the nodes or guests you intend to control.

| Capability | Privilege or role | Suggested ACL path |
| --- | --- | --- |
| Node status, load, tasks | `Sys.Audit`, often via `PVEAuditor` | `/` with propagation or `/nodes/YOUR_NODE` |
| VM/container status and details | `VM.Audit` | `/vms` with propagation or selected `/vms/ID` |
| Storage status | `Datastore.Audit` | `/storage` with propagation or selected stores |
| Guest Start/Shutdown/Reboot/Stop/Reset | `VM.PowerMgmt`, possibly a scoped `PVEVMAdmin` role | Selected `/vms/ID` |
| Host Shutdown/Reboot | Custom role with `Sys.PowerMgmt` | Selected `/nodes/YOUR_NODE` |

Roles may contain additional permissions. Inspect them before assigning broad paths. ProxDash's optional cluster and physical-disk queries can be unavailable on a standalone or restricted server; the screen reports this instead of showing guessed values.

## First run

1. Enter the local HTTPS host or address, normally port `8006`. Add a remote VPN or reverse-proxy address only if you use one. Do not put credentials in a URL.
2. Choose **API token** and enter the full ID plus secret, or choose **username/password**. Ticket login sends the password to Proxmox and renews the ticket when required; write requests include CSRF protection.
3. Select normal system TLS trust when the certificate chains to an Android-trusted CA. For a self-signed certificate, inspect the displayed SHA-256 fingerprint against a trusted source before confirming it. Local and remote addresses have independent pins.
4. Tap **Test connection**. Finish the wizard only after a successful test, then select Local, Remote or Automatic address mode in Settings. Automatic mode tries local first and uses remote on transport failure.

**403 Permission denied** means the credential was recognized but lacks a privilege on a specific ACL path. Read the path/privilege hint in ProxDash. Check token Privilege Separation and propagation, grant the smallest missing permission, and test again. A **401** points to authentication, while a TLS mismatch points to the certificate or pin. The insecure TLS option exists for controlled local use but removes certificate verification.
