## Approach
- Read existing files before writing. Don't re-read unless changed.
- Thorough in reasoning, concise in output.
- Skip files over 100KB unless required.
- No sycophantic openers or closing fluff.
- No emojis or em-dashes.
- Do not guess APIs, versions, flags, commit SHAs, or package names. Verify by reading code or docs before asserting.


## V75 note
Direct USB output lives in `player/usb/` and `audio/decent-usb-audio-driver/` (MIT, vendored). It is opt-in and was written without a build: see ENGINEERING_REPORT_V75_USB_DIRECT.md before changing it.
