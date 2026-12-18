<div align="center">

<h1>CodeHub</h1>

<p><strong>A complete code studio for Android.</strong><br>
Write, run and preview code anywhere — fast, private and fully offline-capable.</p>

[![Download CodeHub APK][badge]][apk]

<sub>One tap · Android 7.0 or newer · Free · No account · No ads</sub>

<sub>[Release notes and older versions][release]</sub>

<p>
<img src="https://img.shields.io/badge/Platform-Android-0D1117?style=flat-square&labelColor=0D1117&color=35D6A0" alt="Platform">
<img src="https://img.shields.io/badge/License-GPLv3-0D1117?style=flat-square&labelColor=0D1117&color=2FB8E6" alt="License">
<img src="https://img.shields.io/badge/Privacy-No%20Account%20·%20No%20Ads-0D1117?style=flat-square&labelColor=0D1117&color=A78BFA" alt="Privacy">
</p>

</div>

---

## Overview

CodeHub brings a full development environment to your phone: a refined editor, instant execution for multiple languages, a live web preview, a debugger and a built-in package manager — in a single, focused app. It requires no account, shows no advertising and keeps your work on your device.

---

## Features

### Languages

| | |
|---|---|
| **Built in** | Python · SQL (SQLite) · HTML · CSS · JavaScript |
| **Add-on packs** | C · C++ · TypeScript · Lua · PHP |
| **Multi-language file** | `.hub` — Python, SQL, HTML, CSS, JavaScript and more together in one file |
| **Documents** | JSON · Markdown · Plain text |

### Editor

- Syntax highlighting for every supported language
- Line numbers, code folding and indentation guides
- Current-line highlighting
- Auto indent, bracket and quote auto-close
- Find, Replace and Go to line
- Code formatting, including format on save
- Intelligent autocomplete with an offline fallback
- Integrated Color Picker
- Extra-keys bar for fast symbol entry
- Adjustable font, size, line spacing, tab size and line wrapping

### Run and Preview

- One-tap run with a clean output console
- Interactive input, Run again, Stop and Clear
- **Script view** — output above your code in portrait, side by side in landscape, so code and result are always visible together
- Web designs are shrunk to fit the output panel, so the entire page can be seen at once
- Live preview for HTML, CSS and JavaScript
- **Default (Device)** and **Desktop Mode** screen resolutions to check a page on phone and computer layouts
- Run time limit and working-folder control
- Optional persistent SQL database

### Debugger

- Start from the ⋮ menu with **Run & Debug**
- Breakpoints
- Step-by-step execution
- Variables, Call Stack and Watch panels
- Optional pause on the first line

### Package Manager

- **Python** — NumPy, Pandas, Matplotlib, SciPy, scikit-learn, OpenCV, Requests, Pillow, Flask, SymPy, Rich and more, with search across the full index
- **JavaScript** — React, Vue, jQuery, Chart.js, Three.js, p5.js, Bootstrap, Axios, Lodash, Day.js, Anime.js, Alpine.js, plus any npm package by name
- Installed and Updates views with storage overview
- Compiler and runtime packs for C, C++, TypeScript, Lua and PHP

### Projects and Files

- Multiple projects with templates: Python, Web, SQL and Empty
- Folders, tabs, recent files and project-wide search
- Rename, duplicate, export and delete
- Project entry-point selection
- Open files from device storage; import and export projects as ZIP

### Reliability

- Auto save with adjustable delay
- Crash recovery for unsaved work
- Automatic safety copy before overwrite or delete
- One-tap backup and restore of all projects

### Keyboard

- Full Bluetooth and USB keyboard support
- Command Palette
- Complete shortcut set — save, run, debug, find, replace, comment, zoom and more
- Every shortcut is customizable

### Personalization

- Themes: CodeHub Dark, GitHub Dark and Monokai
- Editor font and output font controls
- Organized settings: Appearance, Editor, Online, Keyboard, Output, Files, Run & Debug, Packages, Privacy, About

---

## One File, Many Languages

A `.hub` file lets you build a complete program with several languages in a single file. Put each part inside its own tag:

```
<python>
print("Hello from Python")
</python>

<sql>
SELECT 1 + 1 AS answer;
</sql>

<html>
<h1 id="title">Hello</h1>
</html>

<css>
h1 { color: #35D6A0; }
</css>

<js>
document.getElementById("title").textContent = "Hello from CodeHub";
</js>
```

| Tag | Language |
|---|---|
| `<python>` | Python |
| `<sql>` | SQL (SQLite) |
| `<html>` `<css>` `<js>` | Web page — combined into one live preview |
| `<c>` `<cpp>` `<lua>` `<php>` `<ts>` | Add-on languages |

Programs run one after another in the order they appear, and the web parts open as a single page at the end. Suggestions are turned off in `.hub` files, since they hold many languages.

---

## Installation

1. Tap **Download APK** at the top of this page.
2. Open the downloaded file. If Android asks, allow **Install unknown apps** for your browser.
3. Tap **Install**, then open **CodeHub**.

Requires Android 7.0 or newer on an ARM64 device (virtually all modern phones).

---

## Privacy

- No account, no advertising, no tracking
- Projects, files and settings remain on your device
- Internet is the only permission requested and is never used in the background
- Online code suggestions are optional and can be disabled in **Settings → Online**

The full policy is available in the app under **Settings → Privacy → Privacy Policy**.

---

## Team

CodeHub is developed by **wavoflo**.

<table>
<tr>
<td align="center" width="50%">
<strong>Sakib Ahammed</strong><br>
<sub>Co-founder &amp; Developer</sub><br><br>
<a href="https://github.com/skb7z"><img src="https://img.shields.io/badge/GitHub-skb7z-181717?style=for-the-badge&logo=github&logoColor=white" alt="GitHub: skb7z"></a>
</td>
<td align="center" width="50%">
<strong>Akhil Rashed</strong><br>
<sub>Co-founder &amp; Developer</sub><br><br>
<a href="https://github.com/akhil-rashed"><img src="https://img.shields.io/badge/GitHub-akhil--rashed-181717?style=for-the-badge&logo=github&logoColor=white" alt="GitHub: akhil-rashed"></a>
</td>
</tr>
</table>

---

## License

CodeHub is developed by Sakib Ahammed and Akhil Rashed under wavoflo.

This project is licensed under the **GNU General Public License v3.0 (GPLv3)**. See the [LICENSE](LICENSE) file for the full license text.

For questions or licensing inquiries, contact:

<a href="mailto:wavoflo@gmail.com"><img src="https://img.shields.io/badge/Email-wavoflo%40gmail.com-35D6A0?style=for-the-badge&logo=gmail&logoColor=black" alt="Email wavoflo@gmail.com"></a>

---

<div align="center">
<sub>© wavoflo · Released under GPLv3</sub>
</div>

<!--
  ┌──────────────────────────────────────────────────────────────┐
  │  UPDATING THE DOWNLOAD LINK                                  │
  │  After every new build, change the number "build-5" below    │
  │  (two lines) to the new build number, e.g. build-6.          │
  │  Nothing else in this file needs to change.                  │
  └──────────────────────────────────────────────────────────────┘
-->
[apk]: https://github.com/Skb7z/CodeHub/releases/download/build-5/CodeHub.apk
[release]: https://github.com/Skb7z/CodeHub/releases/tag/build-5
[badge]: https://img.shields.io/badge/%E2%AC%87%20%20DOWNLOAD%20APK-Latest%20Version-35D6A0?style=for-the-badge&logo=android&logoColor=black&labelColor=0D1117
