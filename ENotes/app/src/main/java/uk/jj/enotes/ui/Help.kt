// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

private data class HelpItem(val q: String, val a: String)
private data class HelpSection(val title: String, val items: List<HelpItem>)

private val HELP = listOf(
    HelpSection("The important things", listOf(
        HelpItem("What happens if I forget my password?", "Use the 24-character recovery code you wrote down at setup (\"Forgot it?\" on the lock screen). You then choose a new password and get a new code. Without the password or the code, nobody can open your notes, including the app's maker. There is no back door."),
        HelpItem("What if I uninstall ENotes or get a new phone?", "Uninstalling, or clearing ENotes' storage, deletes every note on the phone. Before you do either, make a backup: Settings, Backup, Back up now. On the new phone, install ENotes and choose \"Restore from a backup file\". ENotes checks the whole backup before it replaces anything."),
        HelpItem("How often should I back up?", "After any big change and at least once a month. The Security check shows how old your last backup is. A backup is one encrypted file; keep copies somewhere other than the phone."),
        HelpItem("Which password opens a backup?", "The password (or PIN) you had when you made it. If you change your password later, older backups still open with the old one."),
    )),
    HelpSection("Unlocking", listOf(
        HelpItem("Why does it ask for my password when I have fingerprint on?", "After the phone restarts, and every 72 hours, ENotes asks for the password once. This stops someone using your finger while you sleep from opening ENotes forever."),
        HelpItem("Fingerprint stopped working", "If fingerprints are added or removed on the phone, ENotes turns fingerprint unlock off for safety. Unlock with your password, then turn it back on in Settings."),
        HelpItem("Why do I have to wait after wrong tries?", "After three wrong tries the wait grows: 30 seconds, then 1, 5, 15 and 30 minutes, 1 hour, then 3 hours each time. Changing the phone's date and time doesn't shorten a wait, and restarting the phone starts it again in full. You can also choose to wipe everything after 10 wrong tries (Settings, then Security)."),
        HelpItem("How do I see if someone tried to get in?", "Every wrong password, PIN or recovery code is logged with the time, even while ENotes is locked. A card on the home screen tells you about new ones, and the full list is in Settings, then Security, Wrong tries. The list is encrypted, so only you can read it."),
        HelpItem("What is the photo on a wrong try?", "If you turn it on (Settings, then Security), the front camera takes one photo after each wrong try. It is encrypted the moment it is taken and never goes in your gallery. Android shows its camera dot while it happens. It is off until you turn it on."),
        HelpItem("Can ENotes lock itself when I put the phone down?", "Yes. In Settings, then Security, turn on Lock when turned face down, Lock when shaken, or both. ENotes also locks when the screen turns off and after the time you choose away from it."),
        HelpItem("Why does a note just say \"Locked note\"?", "It has its own lock, or is in a folder that has one, and you haven't opened it since unlocking ENotes. Its title, tags and first words stay hidden until you do. To see the titles you typed, turn on Show titles of locked notes in Settings, then Security. Moving a locked note, or changing or deleting a locked folder, asks for your password first."),
        HelpItem("When does ENotes lock itself?", "When the screen turns off, and when you leave ENotes for longer than the auto-lock time (30 seconds unless you change it). Choosing a file, sharing or printing doesn't count as leaving, for up to 10 minutes. If you are recording when it locks, the recording is stopped and saved in the note."),
    )),
    HelpSection("Writing", listOf(
        HelpItem("Checklists, lists and headings", "Use the bar above the keyboard. Press Enter at the end of a list item for the next one; press Enter on an empty item to stop the list. Tap a checklist box to tick it."),
        HelpItem("Bold, highlight, colour and size", "Select words and tap a button, or tap a button first and then type. The eraser button clears formatting."),
        HelpItem("Linking notes", "Type [[ or tap the link button, then choose a note. Tap a link to open that note. A \"Linked from\" chip shows which notes point here."),
        HelpItem("Templates", "Hold the pencil button, or tap the small button above it. To make your own, open a note, tap ⋮ and choose Save as template."),
        HelpItem("Reading mode", "The book button hides the keyboard and goes full screen. You can still tick boxes and follow links. Tap the pencil to edit again."),
        HelpItem("Getting back an older version", "Tap ⋮ then Version history. ENotes keeps an earlier version when you come back to a note and change it, up to the last 40."),
        HelpItem("Deleted a note by mistake?", "It stays in the recycle bin (side menu) for 30 days. If you cleared a note by accident, it is still there with its earlier versions: tap ⋮ then Version history."),
    )),
    HelpSection("Photos, scans, drawings and recordings", listOf(
        HelpItem("Where do photos taken in ENotes go?", "Only into the note, encrypted. ENotes uses its own camera, so they never appear in your gallery. Photos you add from the gallery have their location and camera details removed."),
        HelpItem("Scanning a document", "+ then Scan a document. Fill the frame with the page, on a darker surface if you can. Drag the corners if needed, pick a look, then Add page or Save PDF."),
        HelpItem("Drawing with the S Pen", "The pen follows pressure, and holding the S Pen's side button while you draw rubs out. Turn on \"Draw with S Pen only\" (tap the chosen pen twice) so your finger scrolls while the pen writes. Two fingers always scroll and zoom."),
        HelpItem("The laser pointer", "Choose the laser in a drawing or a PDF. Its line fades after a moment and is never saved: handy for pointing things out to someone looking at your screen."),
        HelpItem("Writing on a PDF", "Open the PDF in a note and tap Write. To send a copy with your writing on it, tap the download button."),
    )),
    HelpSection("Reminders, widget and sharing", listOf(
        HelpItem("Reminders", "Tap ⋮ then Remind me. The notification only says \"ENotes reminder\". If reminders arrive late, check that ENotes is allowed to send notifications and is not restricted in the phone's battery settings."),
        HelpItem("Widget and quick tile", "Add the ENotes widget from your home screen's widgets list, or the \"New note\" tile from the quick settings panel. They only open ENotes; they never show notes."),
        HelpItem("Sending a note to someone", "Tap ⋮ then Export or share. A protected .enote file stays encrypted with a password you choose and opens in ENotes on their phone. PDF, Markdown and text copies are not encrypted."),
        HelpItem("Bringing notes in", "Settings, Import notes: Google Keep (from Google Takeout), text and Markdown files, or .enote files. From Samsung Notes, save notes as text or PDF first."),
        HelpItem("Changing the name and icon", "Settings, Name and icon on your phone. Choose Notes, Notepad, Memo, Lists or Journal if you'd rather ENotes didn't stand out."),
    )),
    HelpSection("Privacy", listOf(
        HelpItem("Can anyone else read my notes?", "No one can without your password: not the app's maker, not Google or Samsung, and not someone who copies the phone's files. ENotes has no internet permission, so it cannot send anything anywhere. Android's cloud backup is switched off for it."),
        HelpItem("Is it unhackable?", "No app can promise that. The encryption itself (AES-256 with Argon2id and the phone's security chip) is the strongest available. The weak points left are a guessable password and harmful software already on the phone. Use a long password, keep your phone updated and run the Security check."),
        HelpItem("Updates", "ENotes cannot check for updates itself because it has no internet access. Settings, About, Check for updates opens the ENotes page on TorusApps.com in your browser."),
    )),
)

@Composable
fun HelpScreen(nav: Nav) {
    val c = LocalEN.current
    var open by remember { mutableStateOf<String?>(HELP.first().items.first().q) }
    Page("Help", { nav.pop() }) {
        HELP.forEach { sec ->
            SectionLabel(sec.title)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.card).border(1.dp, c.cardBorder, RoundedCornerShape(22.dp))) {
                sec.items.forEachIndexed { i, it ->
                    if (i > 0) Divider1()
                    val isOpen = open == it.q
                    Column(Modifier.fillMaxWidth().clickable { open = if (isOpen) null else it.q }.padding(horizontal = 18.dp, vertical = 14.dp).animateContentSize()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(it.q, style = MaterialTheme.typography.bodyLarge, color = c.text, modifier = Modifier.weight(1f))
                            Icon(if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = c.muted, modifier = Modifier.size(22.dp))
                        }
                        if (isOpen) Text(it.a, style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}
