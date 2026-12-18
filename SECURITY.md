# Security Policy

## Supported Versions
Security fixes target the latest release branch (`main`) and the current pre-release/release tags.

## Reporting a Vulnerability
Please **do not** open a public GitHub issue for security vulnerabilities (such as credential leaks, intent/exported-component hijacking, native memory safety bugs, or unsafe deserialization).

Instead:
- Use GitHub **Private Vulnerability Reporting** ("Security > Advisories > Report a vulnerability") on this repository, or
- Contact the maintainers privately before public disclosure.

Include a clear description, affected file(s) or component(s), reproduction steps or proof of concept, and potential impact.

## Credential & Keystore Handling
- Mixtape does not bundle developer secrets, release keystores, or user tokens in source control.
- User sessions (YouTube account, Spotify `sp_dc` cookie) are stored encrypted with Android Keystore AES-GCM and excluded from Android Auto Backup (`app/src/main/res/xml/backup_rules.xml`, `data_extraction_rules.xml`).
- Diagnostic logs and crash reports pass through `com.example.security.Redactor` to strip tokens and stream URLs.
