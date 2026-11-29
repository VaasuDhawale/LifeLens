# Security hardening

**Fixed and tested.**

- Local peer and Host validation, explicit configured browser origins, same-origin Vite proxy, credential-free CORS, and conservative browser mutation checks. Loopback binds are the supported personal-app deployment.
- Preview and download authorize indexed records and validate local paths. Manual indexing uses declared roots and rejects links and reparse points. Removal invalidates the indexed entry and preserves source bytes.
- File size and type checks apply to multipart uploads and content previews. Type validation examines supported file formats. Active text is served as plain text and response headers restrict sniffing and referrer disclosure. DOCX, PDF, image and OCR parsing have bounded inputs.
- Validation and operational errors return short responses. The Windows launcher disables access logging to avoid retaining local paths and search URLs. Model downloads default to disabled. Model execution and language identification run locally.
- The npm advisory scan initially identified nine packages. After compatible updates it reported zero findings. Installed dependencies were updated without running their lifecycle scripts.

An initial advisory scan of the Python environment reported 181 entries across 16 packages, including inherited software unrelated to LifeLens and repeated advisory aliases. Updates targeted the local virtualenv and the affected application dependencies. See testing and remaining issues for the post-update scan scope. The original environment file was excluded from reports and the checkpoint. No application data was submitted to these advisory services.

The supported environment is a trusted local desktop. Network exposure, user accounts, separate user workspaces, encrypted-at-rest library data, and public deployment are outside the verified configuration.

The final application-only Python audit resolved 72 applicable installed packages without dependency conflicts and reported no known vulnerabilities in that graph. The system-site-packages virtualenv still exposes two unrelated packages with older Pillow constraints, documented under remaining issues.
