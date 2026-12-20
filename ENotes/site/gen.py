# SPDX-License-Identifier: GPL-3.0-only
# ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
# Forks must keep the torusapps.com credit. See NOTICE.
"""Writes every page of the ENotes website into site/out.

Before running: put the release app file beside this script as site/ENotes.apk (so the size and
checksum are right) and run build_assets.py. The More apps list is copied from the hub page
(site/template/apps-block.html, refreshed by fetch_apps_block below or by hand).
"""
import hashlib, html, json, os, shutil

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, 'out')
TPL = os.path.join(HERE, 'template')

APP = 'ENotes'
SLUG = 'enotes'
SITE = f'https://customgpter.github.io/{SLUG}/'
APK_NAME = 'ENotes.apk'
DL = f'https://github.com/CustomGPTer/{SLUG}/releases/latest/download/{APK_NAME}'
ISSUES = f'https://github.com/CustomGPTer/{SLUG}/issues'
VERSION = '1.0'
RELEASED = '22 November 2026'
ISO = '2026-11-22'
ANDROID = 'Android 10 or later'

from build_assets import icon
from screens import SCREENS

apk = os.path.join(HERE, APK_NAME)
APK_BYTES = os.path.getsize(apk)
APK_SHA = hashlib.sha256(open(apk, 'rb').read()).hexdigest()
APK_MB = f'{APK_BYTES / 1e6:.1f} MB'

DESC = ('ENotes is a notes app for Android that encrypts every note, photo, drawing, scan and recording on your phone. '
        'Checklists, S Pen drawing, PDFs, templates, reminders and links between notes. Free, no adverts, no account and no internet permission.')

DOWNLOAD_ICO = '<svg class="ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 4v11"/><path d="M7 10.5l5 5 5-5"/><path d="M5 20h14"/></svg>'
TICK = '<svg class="ico" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="8.5"/><path d="M8.6 12.4l2.3 2.3 4.5-4.9"/></svg>'
GRID = '<svg class="ico" viewBox="0 0 24 24" aria-hidden="true"><rect x="4" y="4" width="6.5" height="6.5" rx="1.6"/><rect x="13.5" y="4" width="6.5" height="6.5" rx="1.6"/><rect x="4" y="13.5" width="6.5" height="6.5" rx="1.6"/><rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.6"/></svg>'
BRAND = f'<a class="brand" href="./" aria-label="{APP} home">{icon("en-icon")}<span>{APP}</span></a>'
e = html.escape


def head(title, desc, path='', extra_css='', ld=()):
    url = SITE + path
    lds = ''.join(f'<script type="application/ld+json">{json.dumps(x, ensure_ascii=False, separators=(",", ":"))}</script>\n' for x in ld)
    return f'''<!DOCTYPE html>
<html lang="en-GB">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{e(title)}</title>
<meta name="description" content="{e(desc)}">
<meta name="author" content="Jonathan Jackson">
<link rel="canonical" href="{url}">
<meta name="theme-color" content="#f4f6fc" media="(prefers-color-scheme: light)">
<meta name="theme-color" content="#0a0d16" media="(prefers-color-scheme: dark)">
<meta property="og:type" content="website">
<meta property="og:site_name" content="{APP}">
<meta property="og:title" content="{e(title)}">
<meta property="og:description" content="{e(desc)}">
<meta property="og:url" content="{url}">
<meta property="og:image" content="{SITE}assets/og.png">
<meta property="og:image:width" content="1200">
<meta property="og:image:height" content="630">
<meta property="og:image:alt" content="ENotes&#x27; home screen with encrypted notes">
<meta property="og:locale" content="en_GB">
<meta name="twitter:card" content="summary_large_image">
<link rel="icon" href="./assets/favicon.svg" type="image/svg+xml">
<link rel="apple-touch-icon" href="./assets/apple-touch-icon.png">
<link rel="preload" href="./assets/fonts/bricolage-grotesque-latin.woff2" as="font" type="font/woff2" crossorigin>
<link rel="preload" href="./assets/fonts/atkinson-hyperlegible-latin-400-normal.woff2" as="font" type="font/woff2" crossorigin>
<link rel="stylesheet" href="./assets/site.css?v=1">
<link rel="stylesheet" href="./assets/house.css?v=2">
<link rel="stylesheet" href="./assets/apps-list.css?v=1">
<script src="./assets/apps-list.js?v=1" defer></script>
{lds}</head>
<body>
<a class="skip" href="#main">Skip to content</a>
'''


def masthead(cur=''):
    def a(href, label, key, cls=''):
        c = f' class="{cls}"' if cls else ''
        cur_attr = ' aria-current="page"' if key == cur else ''
        return f'<li><a{c} href="{href}"{cur_attr}>{label}</a></li>'
    nav = (a('./#features', 'Features', 'features') + a('./compare.html', 'Compare', 'compare') +
           a('./releases.html', 'Releases', 'releases') + a('./more-apps.html', GRID + 'More apps', 'more', 'more-apps'))
    return f'''<header class="masthead">
<div class="wrap">
{BRAND}
<nav aria-label="Main"><ul>{nav}</ul></nav>
<a class="button small" href="{DL}">{DOWNLOAD_ICO}Download</a>
</div>
</header>
'''


FOOTER = f'''<footer class="colophon">
<div class="wrap">
<div>
{BRAND}
<p>&copy; 2026 Jonathan Jackson. {APP} is an independent app.</p>
<p>This site uses no cookies and no tracking.</p>
<p>Set in Bricolage Grotesque and Atkinson Hyperlegible.</p>
</div>
<nav aria-label="The app"><h2>The app</h2><ul>
<li><a href="./">Home</a></li>
<li><a href="./compare.html">Compare</a></li>
<li><a href="./releases.html">Release notes</a></li>
</ul></nav>
<nav aria-label="Legal"><h2>Legal</h2><ul>
<li><a href="./privacy.html">Privacy policy</a></li>
<li><a href="./terms.html">Terms of use</a></li>
<li><a href="./licences.html">Licences</a></li>
</ul></nav>
<nav aria-label="More"><h2>More</h2><ul>
<li><a href="./more-apps.html">More apps</a></li>
<li><a href="https://customgpter.github.io/">All apps</a></li>
<li><a href="{ISSUES}">Contact</a></li>
</ul></nav>
</div>
</footer>
</body>
</html>
'''


def page(name, title, desc, body, cur='', ld=()):
    path = '' if name == 'index.html' else name
    s = head(title, desc, path, ld=ld) + masthead(cur) + body + FOOTER
    open(os.path.join(OUT, name), 'w').write(s)


def doc(inner):
    return f'<main id="main" class="doc">\n<div class="wrap">\n<div class="measure">\n{inner}\n</div>\n</div>\n</main>\n'


# ---------------------------------------------------------------- home page
FEATURES = [
    ('Writing', [
        ('Rich notes and checklists', 'Bold, italic, underline, highlight, colours, sizes, headings, quotes, bullets, numbers and tick-box checklists, with undo and redo.'),
        ('Links between notes', 'Type [[ to link to another note. Each note shows which notes link to it.'),
        ('Templates', 'Eleven ready-made, such as a daily to-do, a meeting or a site diary, and your own saved from any note.'),
        ('Version history', 'An earlier version is kept when you come back to a note and change it, up to the last 40, encrypted like everything else.'),
        ('Folders, tags and smart folders', 'Folders inside folders, colours, tags, pins and favourites, and smart folders such as unfinished to-do lists or notes with reminders.'),
        ('Search', 'Searches titles, text, tags and attachment names, on the phone, with recent searches kept encrypted. A recycle bin keeps deleted notes for 30 days.'),
    ]),
    ('Adding', [
        ('Photos that stay out of the gallery', 'ENotes has its own camera, so photos go only into the note. Photos added from the gallery lose their location and camera details.'),
        ('Document scanner', 'Finds the page edges, straightens the page, and saves one page or many as a PDF in the note.'),
        ('Drawing and the S Pen', 'Pen, pencil, highlighter, eraser and lasso, with pressure, rubbing out with the S Penwith pressure, the pen&#x27;s eraser button and a pen-only mode#x27;s side button, and a pen-only mode. A laser pointer for showing someone your screen is never saved.'),
        ('Voice recordings and PDFs', 'Record straight into a note. Open PDFs inside ENotes, write on them and send a copy with your writing on it.'),
        ('Reminders, widget and tile', 'A reminder on any note, once or repeating. The notification only says &ldquo;ENotes reminder&rdquo;. A home-screen widget and a quick-panel tile start a new note.'),
        ('Sharing and bringing notes in', 'Send a note as a password-protected .enote file, a PDF, Markdown or text. Bring notes in from Google Keep, text and Markdown files.'),
    ]),
    ('Locking', [
        ('Password or PIN, with fingerprint', 'Fingerprint is quick for every day. ENotes still asks for the password after a restart and every 72 hours.'),
        ('A lock on chosen notes and folders', 'Give a note or a folder its own lock, so it needs a fresh unlock even while ENotes is open.'),
        ('Locks itself', 'When the screen turns off, and after the time you choose away from the app.'),
        ('Wrong tries are slowed', 'After four wrong tries the waits grow, up to an hour each time. Wiping everything after ten wrong tries is optional.'),
        ('A plainer name and icon', 'Show ENotes on the home screen as Notes, Notepad, Memo, Lists or Journal.'),
        ('Security check', 'One screen shows what is protecting your notes and what you could do better.'),
    ]),
    ('Read this first', [
        ('Uninstalling ENotes deletes every note', 'Your notes live inside the app and nowhere else. Updating is safe: install the new version over the old one and never uninstall first.'),
        ('Keep a backup file off the phone', 'Settings, Backup makes one encrypted file. It opens with the password you had when you made it. The phone&#x27;s own backup leaves ENotes out on purpose.'),
        ('Nobody can reset your password', 'There is no account and no email reset. Write the 24-character recovery code on paper. Without the password or the code, the notes are gone for good.'),
        ('No syncing between devices', 'ENotes cannot go online, so it does not sync. To move notes, use a backup file or send a protected .enote file.'),
    ]),
]

FAQ = [
    ('Is ENotes really free?', 'Yes. There is no paid version, no subscription and no adverts, and nothing in the app is locked away.'),
    ('Is ENotes on Google Play?', f'No. ENotes is a personal project and is downloaded from this site as an Android app file. It needs {ANDROID}.'),
    ('Do I need a Samsung phone?', 'No. ENotes works on any Android phone or tablet with Android 10 or later. On a Galaxy phone with an S Pen, it uses the pen&#x27;s pressure and its button, and other pressure-sensitive styluses work too.'),
    ('What happens if I uninstall it?', 'Every note is deleted. The notes are stored inside the app, so uninstalling it, or clearing its storage in the phone&#x27;s settings, removes them for good. Make a backup file first. Installing an update over the top is safe and keeps everything.'),
    ('What if I forget my password?', 'On the lock screen tap Forgot it? and type the recovery code you wrote down at setup. You then choose a new password and get a new code. If you have lost the recovery code as well, there is no way in. Nobody, including the developer, can open it for you.'),
    ('How do I move to a new phone?', 'Make a backup file on the old phone and copy it to the new one. Install ENotes on the new phone and choose Restore from a backup file on its first screen, then type the password you had when you made the backup.'),
    ('Can I sync with my tablet or computer?', 'No. Syncing needs the internet, and ENotes has no internet permission, so your notes are never on anyone else&#x27;s computer. To copy notes to another device, use a backup file or a protected .enote file.'),
    ('Does anything leave my phone?', 'Only what you choose to send, such as a backup file or a shared note, and only to where you send it. ENotes does not have Android&#x27;s internet permission, so it has no way to send anything by itself. You can check this in ENotes&#x27; App info, under permissions.'),
    ('Do photos I take go into my gallery?', 'No. ENotes uses its own camera, so photos and scans go only into the note, encrypted. Photos you add from the gallery are copied in with their location and camera details removed. The gallery copy stays where it was until you delete it.'),
    ('Can I bring my Samsung Notes across?', 'Samsung Notes can save a note as a text file or a PDF. Save the notes you want that way, then in ENotes choose Settings, Import notes, or add a PDF to a note. Google Keep notes come across in one go from a Google Takeout file.'),
    ('Is ENotes unhackable?', 'No app can honestly promise that. ENotes makes a lost, stolen or copied phone useless to anyone without your password. It cannot protect open notes from spy software on a rooted phone, from someone watching you type, or from a password that is easy to guess. ENotes is new and has not had an independent security review.'),
    ('How do I update ENotes?', 'Because ENotes cannot go online, it cannot check for updates by itself. In Settings, About, Copy the updates link copies the address of the download page on GitHub. Install the new version over the one you have and every note is kept.'),
]


def index():
    shots = ''.join(
        f'<figure class="shot"><div class="phone"><img src="./assets/screens/{n}.png" alt="{e(cap)}" width="393" height="852" loading="{"eager" if i < 3 else "lazy"}" decoding="async"></div><figcaption>{e(cap)}</figcaption></figure>'
        for i, (n, _, cap) in enumerate(SCREENS))
    groups = ''.join(
        '<div class="group"><h3>' + g + '</h3><dl>' + ''.join(f'<div><dt>{t}</dt><dd>{d}</dd></div>' for t, d in items) + '</dl></div>'
        for g, items in FEATURES)
    faq = ''.join(f'<details><summary>{q}</summary><p>{a}</p></details>' for q, a in FAQ)
    hero_shot = SCREENS[2]
    body = f'''<main id="main">
<div class="hero">
<div class="wrap hero-grid">
<div class="hero-copy">
<h1>Notes that nobody else can read.</h1>
<p class="lede">ENotes is a notes app for Android that encrypts everything you put in it, on your phone: every note, checklist, photo, scan, drawing and voice recording. Without your password it is unreadable, to another app, to someone who takes the phone, and to anyone who copies its storage.</p><p class="lede">It does what a good notes app should, with S Pen drawing, PDFs, templates, reminders and links between notes. It is free, with no adverts, and it cannot go online.</p>

<p class="get" id="download"><a class="button" href="{DL}">{DOWNLOAD_ICO}Download for Android</a><a class="aside" href="#install">How to install</a></p>
<ul class="pills"><li>Version {VERSION}</li><li>{ANDROID}</li><li>{APK_MB}</li></ul>
<p class="facts">Free, with nothing to unlock. No adverts, no account, no tracking. <a href="compare.html">Compare</a> or read the <a href="releases.html">release notes</a>.</p>
<p class="facts">Chrome may say the file might be harmful. It shows this for app files that do not come from Google Play. Choose Download anyway.</p>
</div>
<div class="hero-phone"><div class="phone"><img src="./assets/screens/{hero_shot[0]}.png" alt="{e(hero_shot[2])}" width="393" height="852" fetchpriority="high"></div></div>
</div>
</div>

<section class="promises" aria-label="In short">
<div class="wrap"><ul><li>{TICK}<span><b>Everything encrypted</b><span>AES-256, the moment it is saved.</span></span></li><li>{TICK}<span><b>No adverts</b><span>None in the app and none on this site.</span></span></li><li>{TICK}<span><b>No account</b><span>There is nothing to sign up to.</span></span></li><li>{TICK}<span><b>No internet</b><span>It has no permission to go online.</span></span></li></ul></div>
</section>

<section id="screens" aria-labelledby="screens-h">
<div class="wrap">
<h2 id="screens-h">A look inside</h2>
<p class="intro">These are the real screens, drawn from the app&#x27;s own code with made-up notes. Swipe or scroll sideways to see them all.</p>
<div class="gallery" tabindex="0" role="region" aria-label="Screens from ENotes">{shots}</div>
</div>
</section>

<section id="how" aria-labelledby="how-h">
<div class="wrap">
<h2 id="how-h">How it works</h2>
<p class="intro">Your phone&#x27;s screen lock guards the front door. ENotes is a locked drawer inside: what you write stays scrambled until you open it yourself.</p>
<ol class="steps"><li><h3>Choose a password</h3><p>Pick a password or a PIN, add your fingerprint if you like, and write down the recovery code ENotes shows you. It is shown once.</p></li><li><h3>Write as you always do</h3><p>Notes, checklists, photos, scans, drawings and recordings. Each is encrypted on the phone before it is saved.</p></li><li><h3>Make a backup file</h3><p>One encrypted file, kept somewhere other than the phone. It is your only spare copy.</p></li></ol>
</div>
</section>

<section id="features" aria-labelledby="features-h">
<div class="wrap">
<h2 id="features-h">Everything is in, and all of it is free</h2>
<p class="intro">Nothing below is held back for a paid tier, because there is no paid tier.</p>
<div class="groups">{groups}</div>
</div>
</section>

<section id="privacy" aria-labelledby="privacy-h">
<div class="wrap">
<h2 id="privacy-h">Nothing in it can leave by itself</h2>
<ul class="plain"><li><h3>No internet permission</h3><p>Android shows this in the app&#x27;s permissions. ENotes has no way to send anything anywhere on its own.</p></li><li><h3>Two locks on the key</h3><p>The key that opens your notes is locked with your password, stretched with Argon2id, and again with a key held in the phone&#x27;s security chip.</p></li><li><h3>Nothing to capture</h3><p>Screenshots and the recent-apps preview are blocked, the keyboard is asked not to learn what you type, and copied text is cleared.</p></li></ul>
</div>
</section>

<section id="install" aria-labelledby="install-h">
<div class="wrap">
<h2 id="install-h">Installing and updating</h2>
<p class="intro">ENotes is not on Google Play, so your phone asks a couple of extra questions the first time.</p>
<ol class="steps"><li><h3>Download the app file</h3><p>Tap Download on your phone. The file is called {APK_NAME} and is about {APK_MB}. If Chrome says the file might be harmful, choose Download anyway.</p></li><li><h3>Allow the install</h3><p>Open the file. The first time, Android asks you to allow your browser to install apps. Allow it, go back and tap Install. If Google Play Protect steps in, choose More details, then Install anyway.</p></li><li><h3>Updating later</h3><p>Install the new file over the old one and every note is kept. Never uninstall first.</p></li></ol>
<p class="after-table">Version {VERSION}, released {RELEASED}. See the <a href="releases.html">release notes</a>, or <a href="releases.html#checking">check your download</a>.</p>
</div>
</section>

<section id="questions" aria-labelledby="questions-h">
<div class="wrap">
<h2 id="questions-h">Questions</h2>
<div class="faq">{faq}</div>
</div>
</section>

<section class="closing" aria-labelledby="closing-h">
<div class="wrap">
<div><h2 id="closing-h">Your notes, for your eyes only</h2><p>Free, with no adverts and nothing to unlock. Made by the developer of several other free Android apps: <a href="more-apps.html">see them all</a>.</p></div>
<a class="button" href="{DL}">{DOWNLOAD_ICO}Download for Android</a>
</div>
</section>
</main>
'''
    plain = lambda s: html.unescape(s).replace('&ldquo;', '').replace('&rdquo;', '')
    ld = [
        {"@context": "https://schema.org", "@type": "SoftwareApplication", "name": APP, "url": SITE, "description": DESC,
         "applicationCategory": "ProductivityApplication", "operatingSystem": ANDROID, "softwareVersion": VERSION,
         "downloadUrl": DL, "releaseNotes": SITE + "releases.html", "offers": {"@type": "Offer", "price": "0", "priceCurrency": "GBP"},
         "inLanguage": "en-GB", "image": SITE + "assets/og.png",
         "featureList": [plain(t) for _, items in FEATURES for t, _ in items],
         "author": {"@type": "Person", "name": "Jonathan Jackson"}},
        {"@context": "https://schema.org", "@type": "FAQPage", "mainEntity": [
            {"@type": "Question", "name": plain(q), "acceptedAnswer": {"@type": "Answer", "text": plain(a)}} for q, a in FAQ]},
    ]
    page('index.html', 'ENotes: free encrypted notes for Android that cannot go online', DESC, body, ld=ld)


# ---------------------------------------------------------------- compare
SN = 'https://www.samsung.com/us/support/answer/ANS10001384/'
SC = 'https://www.samsungcloud.com/en/about/what-is-samsung-cloud'
GK = 'https://play.google.com/store/apps/details?id=com.google.android.keep&hl=en_GB'
ROWS = [
    ('Every note encrypted on the phone with your password', ('yes', 'Yes, AES-256-GCM'), ('na', 'Notes you choose to lock', SN, ''), ('na', 'Encrypted in transit', GK, 'Its Data safety section')),
    ('Lock without signing in to an account', ('yes', 'Yes'), ('na', 'Needs a Samsung account', SN, 'To lock notes'), ('na', '&ndash;', '', '')),
    ('Notes never leave the phone by themselves', ('yes', 'Yes: no internet permission'), ('na', 'Syncs to Samsung Cloud', SC, 'When you are signed in'), ('na', 'Syncs across your devices', GK, '')),
    ('Collects no data', ('yes', 'Yes'), ('na', '&ndash;', '', ''), ('na', 'May collect location, personal info and more', GK, 'Its Data safety section')),
    ('Recovery code if you forget the password', ('yes', 'Yes'), ('na', '&ndash;', '', ''), ('na', '&ndash;', '', '')),
    ('Wrong passwords are slowed down', ('yes', 'Yes, waits grow to an hour'), ('na', '&ndash;', '', ''), ('na', '&ndash;', '', '')),
    ('Encrypted backup file you keep', ('yes', 'Yes'), ('na', '&ndash;', '', ''), ('na', '&ndash;', '', '')),
    ('Version history', ('yes', 'Last 40 versions'), ('na', '&ndash;', '', ''), ('na', '&ndash;', '', '')),
    ('Screenshots blocked', ('yes', 'Yes'), ('na', '&ndash;', '', ''), ('na', '&ndash;', '', '')),
]


def compare():
    def cell(app, c, ours=False):
        cls, text = c[0], c[1]
        link, small = (c[2], c[3]) if len(c) > 2 else ('', '')
        v = f'<a href="{link}">{text}</a>' if link else text
        if small:
            v += f'<small>{small}</small>'
        return f'<td class="{cls}{" ours" if ours else ""}"><span class="app">{app}</span><span class="v">{v}</span></td>'
    rows = ''.join(f'<tr><th scope="row">{r[0]}</th>{cell(APP, r[1], True)}{cell("Samsung Notes", r[2])}{cell("Google Keep", r[3])}</tr>\n' for r in ROWS)
    body = doc(f'''<h1>ENotes beside Samsung Notes and Google Keep</h1>
<p class="lede">Samsung Notes and Google Keep are good notes apps. ENotes is built for one thing they are not: notes that are encrypted with your own password and never leave the phone. This page sets them side by side, using only what Samsung and Google say about their own apps.</p>
<p class="get"><a class="button" href="{DL}">{DOWNLOAD_ICO}Download for Android</a></p>
<h2 id="table">Keeping notes private</h2>
<p>The other columns show only what each maker&#x27;s own pages say. A dash means those pages do not mention it, not that the app cannot do it.</p>
</div>
<div class="scroll">
<table class="cmp">
<thead><tr><th scope="col">Feature</th><th scope="col" class="ours">{APP}<small>Free, no paid version</small></th><th scope="col">Samsung Notes<small>Samsung</small></th><th scope="col">Google Keep<small>Google</small></th></tr></thead>
<tbody>
{rows}</tbody>
</table>
</div>
<div class="measure">
<p class="key"><strong class="yes">Yes</strong> In the free app. <strong>&ndash;</strong> Not offered, or not stated on the maker&#x27;s own pages.</p>
<p class="key">Checked on {RELEASED} against each maker&#x27;s own pages. Samsung Notes: <a href="{SN}">Use Samsung Notes features and settings</a> and <a href="{SC}">What is Samsung Cloud?</a>; Google Keep: <a href="{GK}">Google Play listing</a>.</p>
<h2>What ENotes does not do</h2><p>ENotes does not sync between devices, has no web or computer version, and cannot share a note for others to edit with you. It does not turn handwriting into typed text or read text out of photos. It is not on Google Play, so you install it from this site, and because it cannot go online it cannot update itself.</p><h2>Where the others do more</h2><p>Samsung Notes syncs across Galaxy phones, tablets and computers through Samsung Cloud, and is built into Galaxy phones. Google Keep syncs across devices and the web and lets you share notes with other people. Both are made by large companies and come ready installed on many phones.</p>
<h2 id="wrong">If something here is out of date</h2>
<p>Apps change. If a row is no longer right, <a href="{ISSUES}">open an issue on GitHub</a> and it will be corrected.''')
    page('compare.html', 'ENotes compared with Samsung Notes and Google Keep', 'How ENotes, Samsung Notes and Google Keep compare on keeping notes private, using only what each maker says.', body, 'compare')


# ---------------------------------------------------------------- releases
NOTES_10 = [
    'Every note, title, tag, folder name, attachment, version and search history encrypted on the phone with AES-256-GCM.',
    'The main key is locked with your password or PIN (Argon2id, 64 MiB) and again with a key in the phone&#x27;s security chip (StrongBox where the phone has one, otherwise its secure hardware).',
    'A 24-character recovery code shown at setup, and a way to make a new one.',
    'Fingerprint unlock, with the password needed after a restart and every 72 hours.',
    'Growing waits after four wrong tries, and an optional wipe after ten.',
    'Locking when the screen turns off and after a chosen time away. A separate lock for chosen notes and folders.',
    'Rich text: bold, italic, underline, strikethrough, highlight, colours, sizes, headings, quotes, bullets, numbers and checklists, with undo and redo.',
    'Photos, an in-app camera, a document scanner that saves PDFs, drawings with S Pen pressure and a laser pointer, voice recordings, PDFs you can write on, and any other file.',
    'Links between notes, templates, version history, reminders, a home-screen widget and a quick-panel tile.',
    'Folders, colours, tags, pins, favourites, smart folders, search and a 30-day recycle bin.',
    'Sharing as a password-protected .enote file, PDF, Markdown or text, and printing. Importing from Google Keep, text, Markdown and .enote files.',
    'An encrypted backup file and restore, with nothing included in the phone&#x27;s own backup.',
    'A security check, a page explaining how your notes are protected, and Help.',
    'Light, dark and black themes, eight accent colours, four note fonts, and a choice of plainer names and icons.',
    'Screenshots blocked, a private keyboard, copied text cleared after 30 seconds, and no internet permission.',
]


def releases():
    items = ''.join(f'<li>{n}</li>' for n in NOTES_10)
    body = doc(f'''<h1>Release notes</h1>
<p class="lede">What changed in each version of {APP}. The newest is at the top.</p>
<section class="release" id="v{VERSION}"><h2><span class="ver">Version {VERSION}</span> <span class="when">{RELEASED}</span><span class="tag">Latest</span></h2><ul>{items}</ul></section>
<h2 id="checking">Checking your download</h2>
<p>The file for version {VERSION} is called <code>{APK_NAME}</code>. It is {APK_MB} ({APK_BYTES:,} bytes). Its SHA-256 checksum is:</p>
<p><code class="sum">{APK_SHA}</code></p>
<p>On Windows, run <code>certutil -hashfile {APK_NAME} SHA256</code> and compare. Every version is signed with the same key, so each one installs over the last and keeps your notes.</p>
<p>Older versions are on the <a href="https://github.com/CustomGPTer/{SLUG}/releases">GitHub releases page</a>.</p>''')
    page('releases.html', 'ENotes release notes', 'What changed in each version of ENotes, and how to check your download.', body, 'releases')
    notes = '\n'.join('- ' + html.unescape(n) for n in NOTES_10)
    open(os.path.join(OUT, 'NOTES.md'), 'w').write(f'ENotes {VERSION}, released {RELEASED}.\n\n{notes}\n\nSHA-256 of {APK_NAME}: {APK_SHA}\n')


# ---------------------------------------------------------------- privacy, terms, licences
def privacy():
    reach = [
        ('Camera', 'To take photos and scan documents inside ENotes', 'Only while the ENotes camera is open. Android shows its camera indicator'),
        ('Microphone', 'To record a voice note', 'Only while you are recording. Android shows its microphone indicator'),
        ('Notifications', 'To show a reminder. The notification only says &ldquo;ENotes reminder&rdquo;', 'Only for reminders you set'),
        ('Alarms and reminders', 'To ring a reminder at the exact time', 'Only for reminders you set'),
        ('Starting when the phone starts', 'To set reminders again after a restart', 'Once, after the phone starts'),
        ('Fingerprint', 'To ask Android to confirm it is you. ENotes never receives your fingerprint', 'Only if you turn on fingerprint unlock'),
        ('Files you choose', 'To add a photo, PDF or other file to a note, or to import notes', 'Only the files you pick in the phone&#x27;s file picker or send with Share. ENotes has no permission to browse your storage'),
        ('A place you choose to save to', 'To write a backup file, or a copy of a note or attachment you decide to take out', 'Only when you ask, to the place you pick'),
        ('Another app you choose', 'To share, print or open a note or attachment in that app', 'Only when you choose it and confirm the warning. That app can then read what you sent it'),
        ('The clipboard', 'To hold text you copy, marked as private and cleared after 30 seconds', 'Only when you copy'),
        ('The phone&#x27;s security hardware', 'To hold keys that cannot be copied off the phone', 'Whenever ENotes is set up, opened or changed'),
    ]
    rows = ''.join(f'<tr><th scope="row">{a}</th><td>{b}</td><td>{c}</td></tr>' for a, b, c in reach)
    body = doc(f'''<h1>Privacy policy</h1>
<p class="lede">Last updated {RELEASED}. This policy covers the {APP} app for Android (package uk.jj.enotes) and this website. {APP} is made by Jonathan Jackson, an individual developer in the United Kingdom.</p>
<h2 id="short">The short version</h2><ul>
<li>ENotes does not have Android&#x27;s internet permission. It cannot send anything from your phone, to the developer or to anyone else.</li>
<li>ENotes has no accounts and no servers. The developer receives nothing from your phone and cannot see, open or recover your notes.</li>
<li>There is no advertising and no analytics in the app.</li>
<li>Everything ENotes keeps is on your phone, encrypted, in storage that other apps cannot read. It is deleted when you uninstall the app.</li>
</ul><h2 id="stays">What stays on your phone</h2><p>ENotes keeps the following in its private storage, encrypted:</p>
<ul>
<li>Your notes, with their titles, text, tags, colours and folders.</li>
<li>Photos, scans, drawings, recordings, PDFs and other files you add to notes.</li>
<li>Earlier versions of your notes, your own templates and your recent searches.</li>
<li>The key that opens your notes, stored only in locked form: locked with your password, with your recovery code, and, if you turn it on, with a key released by your fingerprint. Your password and recovery code are never stored.</li>
</ul>
<p>Two things are kept unencrypted, because Android needs them while ENotes is locked: your settings (such as the theme and the auto-lock time), and for each reminder its time, whether it repeats and a random number that points to the note. The note itself, and what it says, stay encrypted.</p>
<p>None of this is included in Android&#x27;s backup or in a transfer to a new phone. The only copies that leave the app are a backup file or a note you share, and only when you make one and choose where it goes.</p><h2 id="reach">What the app can reach</h2><table>
<thead><tr><th scope="col">Access</th><th scope="col">Why</th><th scope="col">When</th></tr></thead>
<tbody>
{rows}
</tbody>
</table>
<p class="after-table">ENotes does not ask for the internet, your contacts, your location, your messages or access to all your files.</p><h2 id="services">Services the app contacts</h2><p>None. ENotes has no internet permission and contacts nothing. Copy the updates link in Settings copies the address of the download page on GitHub; if you open it in your browser, what happens then is between your browser and GitHub, as described under This website.</p><h2 id="others">Other people</h2><p>Your notes, photos and recordings may be about other people. They stay on your phone and are yours to manage, and you are responsible for how you use them.</p><h2 id="deleting">Keeping and deleting your data</h2><ul>
<li>A note you delete goes to the recycle bin for 30 days and is then removed with its attachments and earlier versions. You can empty the bin at any time.</li>
<li><span class="path">Settings &rsaquo; Delete everything</span> destroys the keys and then every note.</li>
<li>Clearing the app&#x27;s storage or uninstalling ENotes deletes everything it holds.</li>
<li>A backup file, or a note you have shared or exported, is an ordinary file wherever you saved or sent it. Delete it there when you no longer want it.</li>
<li>Nothing is held anywhere else, so there is nothing further to delete.</li>
</ul><h2 id="rights">Your rights</h2><p>UK and EU data protection law gives you rights over personal data that an organisation holds about you, including the right to see it, correct it and have it deleted.</p>
<p>The developer of ENotes holds no personal data about you: there is no account, no server and no log of who uses the app. What ENotes stores is on your own phone, where you control it directly using the steps above. If you need help, use the contact link below. You also have the right to complain to the Information Commissioner&#x27;s Office at <a href="https://ico.org.uk/">ico.org.uk</a>.</p><h2 id="security">Security</h2><p>Notes and attachments are encrypted with AES-256-GCM, using keys made for each kind of data from one main key. Your password is stretched with Argon2id and is never stored. The main key is also locked with a key held in the phone&#x27;s security hardware. Because ENotes cannot go online, nothing it holds can be taken over a network through the app.</p>
<p>No software is free of faults, and ENotes has not had an independent security review. It cannot protect open notes from software with full control of a rooted phone.</p><h2 id="website">This website</h2><p>This site sets no cookies and has no analytics or advertising. It is hosted by GitHub Pages, and the app file is downloaded from GitHub Releases. GitHub, as the host, receives the technical details any web server sees, such as your IP address and browser type, and handles them under the <a href="https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement">GitHub privacy statement</a>. The developer does not receive them.</p><h2 id="children">Children</h2><p>ENotes is not aimed at children and collects nothing from anyone. A parent or guardian should decide whether a child uses it.</p>
<h2 id="contact">Contact</h2>
<p>Questions about this policy can be raised on <a href="{ISSUES}">GitHub</a>. This policy was last updated on {RELEASED}.</p>''')
    page('privacy.html', 'ENotes privacy policy', 'ENotes has no internet permission, no account and no analytics. What it stores, all on your phone, and what it can reach.', body)


def terms():
    body = doc(f'''<h1>Terms of use</h1>
<p class="lede">Plain terms for a free app. By installing {APP} you agree to them.</p>
<h2 id="who">Who provides ENotes</h2><p>ENotes is an independent app made by Jonathan Jackson, an individual developer in the United Kingdom. It is a personal project, offered free of charge, and is not connected with Google, with Samsung or any other phone maker, or with the maker of any other app. Samsung Notes and S Pen are trademarks of Samsung Electronics, and Google Keep is a trademark of Google LLC.</p><h2 id="licence">Your licence</h2><p>You may install ENotes and use it free of charge, at home or at work, on as many devices as you like, and pass the app file on to other people free of charge.</p>
<p>The app&rsquo;s source code is not published, and a changed copy must not be passed off as ENotes. ENotes includes software made by other people; those parts are yours to use under their own licences, which are listed on the <a href="licences.html">licences page</a>.</p><h2 id="fairly">Using ENotes fairly</h2><ul>
<li>Use ENotes on a phone or tablet that is yours, or that you have permission to manage.</li>
<li>Do not use ENotes to store anything it is unlawful for you to hold.</li>
<li>Photos and recordings you make can capture other people. You are responsible for making them lawfully and for what you do with them.</li>
</ul><h2 id="keys">Your password and recovery code</h2><ul>
<li>Your password or PIN, your recovery code and any .enote file password are yours alone. The developer never sees them and cannot recover them for you.</li>
<li>Write the recovery code down when ENotes shows it. It is shown once.</li>
<li>If you forget your password and have lost the recovery code, your notes cannot be recovered by anyone.</li>
<li>If you turn on &ldquo;Wipe after 10 wrong tries&rdquo;, anyone who enters the wrong password that many times deletes every note.</li>
</ul><h2 id="files">Your notes are your responsibility</h2><ul>
<li>Your notes are stored inside the app on your phone and nowhere else. Uninstalling ENotes, clearing its storage, resetting the phone, or losing or breaking the phone deletes them.</li>
<li>Keeping a backup file, somewhere other than the phone, is up to you. The phone&#x27;s own backup does not include ENotes.</li>
<li>A note you export as a PDF, Markdown or text file, an attachment you save or open in another app, and anything you print, are no longer protected by ENotes.</li>
<li>Photos you add from the gallery are copied into ENotes. The gallery copy, and any copy in a cloud photo service, stays there until you delete it.</li>
</ul><h2 id="cannot">What ENotes cannot do</h2><p>ENotes encrypts your notes so that they cannot be read without your password. It is not a substitute for your phone&#x27;s own screen lock. It cannot protect open notes from software that has full control of a rooted phone, from someone watching you type, or from a password that is easy to guess. ENotes has not had an independent security review. Do not rely on ENotes alone to protect information whose loss or exposure would cause serious harm.</p><h2 id="liability">Liability</h2><p>As far as the law allows, the developer is not liable for loss of data, for being locked out of ENotes, for someone gaining access to your notes, for a reminder that does not ring, or for any indirect loss that comes from using or being unable to use ENotes.</p>
<p>Nothing in these terms limits liability that cannot legally be limited, including liability for death or personal injury caused by negligence, or for fraud. Nothing in these terms affects your statutory rights as a consumer.</p><h2 id="ending">Ending these terms</h2><p>You can stop using ENotes at any time. Back up or export anything you want to keep first: uninstalling deletes every note. The <a href="privacy.html">privacy policy</a> explains what uninstalling removes.</p>
<h2 id="no-warranty">No warranty</h2>
<p>ENotes is free and provided as it is, without any warranty. As far as the law allows, the developer is not liable for any loss that comes from using it. Nothing in these terms limits rights you have by law that cannot be limited.</p>
<h2 id="governing">The law that applies</h2>
<p>These terms are governed by the law of England and Wales.</p>
<p>Last updated on {RELEASED}.</p>''')
    page('terms.html', 'ENotes terms of use', 'Plain terms for ENotes, a free encrypted notes app for Android.', body)


def licences():
    parts = [
        ('Bouncy Castle', 'Argon2id, which stretches your password', 'MIT-style Bouncy Castle Licence. Copyright &copy; The Legion of the Bouncy Castle Inc.'),
        ('AndroidX and Jetpack Compose', 'The screens, and the plumbing every Android app needs', 'Apache License 2.0. Copyright &copy; The Android Open Source Project'),
        ('Material components and icons', 'Buttons, lists, switches and icons', 'Apache License 2.0. Copyright &copy; Google LLC'),
        ('AndroidX Biometric', 'Asking Android to check a fingerprint', 'Apache License 2.0. Copyright &copy; The Android Open Source Project'),
        ('CameraX', 'The camera and the document scanner', 'Apache License 2.0. Copyright &copy; The Android Open Source Project'),
        ('AndroidX ExifInterface', 'Showing photos the right way up and removing their location', 'Apache License 2.0. Copyright &copy; The Android Open Source Project'),
        ('Kotlin, kotlinx.coroutines and kotlinx.serialization', 'The language the app is written in, background work and saving data', 'Apache License 2.0. Copyright &copy; JetBrains s.r.o. and Kotlin contributors'),
    ]
    rows = ''.join(f'<tr><th scope="row">{a}</th><td>{b}</td><td>{c}</td></tr>' for a, b, c in parts)
    body = doc(f'''<h1>Licences</h1>
<p class="lede">{APP} is built with the help of open-source software. Thank you to everyone who made it.</p>
<div class="scroll"><table><thead><tr><th scope="col">Part</th><th scope="col">What it does in ENotes</th><th scope="col">Licence</th></tr></thead><tbody>{rows}</tbody></table></div>
<p>Full licence texts come with each project. To ask about any of them, open an issue on GitHub.</p>
<p>The typefaces on this site are Bricolage Grotesque and Atkinson Hyperlegible, both under the SIL Open Font License 1.1.</p>''')
    page('licences.html', 'ENotes licences', 'The open-source software ENotes is built with.', body)


def more_apps():
    block = open(os.path.join(TPL, 'apps-block.html')).read()
    names = []
    import re
    for m in re.finditer(r'<li class="mapp[^>]*>.*?<h3>([^<]+)</h3>.*?<a class="mapp-site" href="([^"]+)"', block, re.S):
        names.append((html.unescape(m.group(1)), m.group(2)))
    ld = [{"@context": "https://schema.org", "@type": "ItemList", "name": f"Apps from the maker of {APP}", "url": SITE + "more-apps.html",
           "itemListElement": [{"@type": "ListItem", "position": i + 1, "name": n, "url": u} for i, (n, u) in enumerate(names)]}]
    body = f'''<main id="main" class="doc">
<div class="wrap">
<div class="measure">
<h1>More apps</h1>
<p class="lede">{APP} has siblings. Each is an Android app by the same developer, free, with no adverts and nothing to unlock. Each button downloads the newest app file straight from that app&#x27;s own page on GitHub.</p>
</div>
{block}
</div>
</main>
'''
    page('more-apps.html', f'More free Android apps from the maker of {APP}', f'Every free Android app from the maker of {APP}, by category, each with its own website and download.', body, 'more', ld=ld)


def small_files():
    s = head('Page not found: ENotes', 'This page is not here.', '404.html')
    s = s.replace('./assets/', f'/{SLUG}/assets/')
    s += masthead().replace('href="./', f'href="/{SLUG}/')
    s += f'''<main id="main" class="doc"><div class="wrap"><div class="measure">
<h1>Page not found</h1>
<p class="lede">The page you were after is not here. It may have moved, or the address may have a typing mistake.</p>
<p><a class="button" href="/{SLUG}/">Go to the {APP} home page</a></p>
</div></div></main>
''' + FOOTER.replace('href="./', f'href="/{SLUG}/')
    open(os.path.join(OUT, '404.html'), 'w').write(s)
    open(os.path.join(OUT, 'robots.txt'), 'w').write(f'User-agent: *\nAllow: /\n\nSitemap: {SITE}sitemap.xml\n')
    urls = ['', 'compare.html', 'releases.html', 'privacy.html', 'terms.html', 'licences.html', 'more-apps.html']
    open(os.path.join(OUT, 'sitemap.xml'), 'w').write('<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n' +
        ''.join(f'  <url><loc>{SITE}{u}</loc><lastmod>{ISO}</lastmod></url>\n' for u in urls) + '</urlset>\n')
    open(os.path.join(OUT, 'README.md'), 'w').write(f'# {APP}\n\n{DESC}\n\nWebsite: {SITE}\n\nDownload: {DL}\n')
    open(os.path.join(OUT, '.nojekyll'), 'w').write('')
    os.makedirs(os.path.join(OUT, '.github', 'workflows'), exist_ok=True)
    open(os.path.join(OUT, '.github', 'workflows', 'release.yml'), 'w').write(f'''# Publishes a release with the app file held on the dist branch.
# Run it from the Actions tab and give the version, such as 1.0.
name: Release
on:
  workflow_dispatch:
    inputs:
      version:
        description: Version to release, such as 1.0
        required: true
permissions:
  contents: write
jobs:
  release:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
        with:
          ref: dist
      - name: Publish the release
        run: gh release create "v${{{{ inputs.version }}}}" {APK_NAME} --target main --title "{APP} ${{{{ inputs.version }}}}" --notes-file NOTES.md
        env:
          GH_TOKEN: ${{{{ github.token }}}}
''')


if __name__ == '__main__':
    if os.path.isdir(OUT):
        shutil.rmtree(OUT)
    os.makedirs(OUT)
    shutil.copytree(os.path.join(TPL, 'assets'), os.path.join(OUT, 'assets'))
    index(); compare(); releases(); privacy(); terms(); licences(); more_apps(); small_files()
    print('site written', APK_BYTES, APK_SHA)
