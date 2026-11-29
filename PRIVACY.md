# Robot's privacy policy

This policy applies to Robot 1.0.0 and later. Last changed 14 Nov 2026 (car mode's next turn, read from your maps app's navigation notification, and what car mode keeps to pick up where you left off, 2.0.0; earlier, 13 Nov 2026: turning off Robot's network access also stops Tor for Robot to Robot, 1.4.1; earlier, 12 Nov 2026: what the network-state permission reads: downloads wait while you roam, and Robot to Robot's look at your networks, 1.4; earlier, 11 Nov 2026: the sealed History, Notes, People and transcripts, ready answers, scam warnings and Tor bridges on your home network, 1.4; earlier, 8 Nov 2026: the timers record, 1.2.3; every permission and notice now listed, and the alarms for routines and temporary copies; 1.1: the car screen's message panels, Robot Files and travel mode, files in backups, the speeds and GPU check kept on the phone, the chip in reports, Phone lock, backups, skills and what Robot's model is told about them, the Support page, the two new permissions, the date and country a helper's first message carries, up to 5 result pages for a web search, when GitHub receives a feedback issue, and the Phone permission during a phone lock; since then: Lists, the journal of what you add while the phone is locked, the list widget and what your home-screen app sees, and what History keeps of a list; Skills connections, what each kind sends and when, the first-use card, connections and their keys in backups, and the network type Robot reads for them; Robot to Robot; what "What went online" keeps of a web search; files you attach that hold something private; and what History keeps after a list is read; Today, the Calendar tab and private events, what the calendar is read for, and what the morning brief says of your lists and note; Today and private events restore only from your own backup; Today's weather card, which goes online when you tap it, the Robot today widget and the day summary on the lock screen; news on Today, feeds on your own server and token feed addresses; 1.3: MCP servers, plans and drafts with a helper, and what stays on the phone when you export, import or sign a skill; 1.4: History, Notes and People sealed with keys of Robot's own).

## The short version

Robot does not collect anything about you. There is no account, no analytics, no ads, no crash reporting and no tracking.
I receive nothing from your phone. Robot goes online only for the things listed below, and only
when you start them (a skill you run that uses one of your connections counts), except the daily check for updates and, on Wi-Fi, the download of an update it found, and, once
you set up Termux, a weekly check for a newer Termux, once you add a news feed to Today, a fetch of your feeds once a
day (12, below), which you can each turn off, and, once you turn on Robot to Robot, the
connections it keeps with the Robots you've paired with (below).

## What stays on your phone

- What you say. Robot listens for its wake words on the phone. Your voice is turned into text on the phone, kept in
  the phone's working memory (RAM) only, and never written to storage. No recording is made.
- What Robot answers. The AI model runs on the phone. Your questions and its answers don't leave the phone unless you
  ask a helper (below).
- What you keep. Your conversations (Settings › History › Save conversations, on by default; screenshots, photos and
  screen text only if you turn on "Keep screenshots and photos in history" in Settings › Safety & privacy), your notes,
  the people you add or let Robot learn, and your settings. They are kept in Robot's private storage on the phone, and
  from Robot 1.4, History (your conversations), Notes, People and conversation transcripts are also sealed there with keys of Robot's own, kept in the phone's secure hardware. Robot turns off Android backup and device-to-device transfer, so nothing is copied to a cloud, and uninstalling Robot deletes
  them. You can delete conversations in Settings › History.
- Private events (Calendar tab › Add an event › Private event). A private event is kept only in Robot, never in the
  phone's calendar or in Android's backups. It is sealed on the phone with a key in Android's Keystore that
  works only while the phone is unlocked, so Robot reads and writes the file only then. Robot never writes
  over a file it can't read: if that happens, the Calendar tab offers Start over, which keeps the old file aside on the
  phone (events.enc.bad) and starts with no private events; nothing is deleted. Robot may change only your private
  events and the events it added itself (it keeps those event ids on the phone, outside any backup); another app's
  event opens in your calendar app. Today's order, whether it is your home page and the note it shows are kept in a
  small file in Robot's private storage.
- What Robot reads for you. Your contacts and calendar (to text "Mom" or say what's on tomorrow), the screen when you
  ask about it, a photo you attach, your largest photos and videos when you ask it to free space: read on the phone, for
  the question you asked. The exception is the calendar when Today or the Calendar tab is on screen: Robot reads it
  there when the page opens and again when something it shows has changed (it checks about once a minute whether
  anything did; an unchanged page is not read again), to draw the page, and for the morning brief, with the phone's calendars (read only) and
  your private events together. Nothing read this way is saved or sent.
- What's playing, when you ask. Robot asks the music app you picked, and no other, for the title and artist through that
  app's own media service (this doesn't use notification access), then shows and says them. History and the rest of the
  conversation keep a placeholder instead, the voice log keeps a code, and they're never saved or sent. Which app you
  picked is kept with your settings.
- What Robot remembers (Settings › Memory, on by default): only what you ask it to remember ("remember that …"),
  what you keep from a card, or what you import from a memory export. It is kept in one file encrypted again, beyond
  Android's own storage encryption, with a key in your phone's secure hardware (Android Keystore, AES-256-GCM) that
  works only while the phone is unlocked, so it can't be read on a locked phone, not even after the first unlock, unless
  you turn on "Use memory on the lock screen" (which lets it be read there, never changed: nothing is saved to or
  removed from memory on a locked phone). Something that looks like a password, a PIN, a code or a card number is kept
  as a private item: never spoken unless you allow it, never on the lock screen, never sent to a helper. You can see,
  edit, export and delete every item in Settings › Memory; Export writes a plain, unencrypted file to the place you
  pick, after a warning; Import reads only the export file you pick in Android's file picker, on an unlocked phone,
  shows what it would add before anything is written, keeps nothing of the file but the memories you import (encrypted
  as the rest), and then offers to delete it. History keeps which items an answer used (their ids), never their words.
  Nothing from a message becomes memory by itself.
- Search by meaning (Settings › Memory, off until you download the search model): Robot turns each memory item into a
  list of numbers (a vector) on the phone, so a question finds an item by what it means, not only by its words. The
  vectors are kept beside memory, in a file sealed with memory's own key, so they can't be read on a locked phone
  either. Private items get no vector. Deleting an item drops its vector the next time
  Robot looks in memory; deleting the search model deletes every
  vector. Backups don't include them: Robot makes them again from your items. Nothing of this leaves the phone.
- Scam warnings (1.4, part of reading your messages): when a text Robot reads to you looks like a scam, Robot says a fixed line first. Code on the phone decides, on text already in working memory: no network is used, no link is opened or fetched, and nothing is blocked, deleted, sent or kept. No model writes the line. Locked, Robot says only how many conversations look like a scam.
- Your messages (off unless you turn on Settings › Messages, and then only for the apps you choose there): Robot
  reads the messages in those apps' notifications, through Android's notification access, to read them to you,
  summarize, translate or answer them. It needs no SMS permission and reads no message history. Their words stay in the
  phone's working memory (RAM) only, while the notification is there (or for the hour or day you choose), and are never
  written to storage: History keeps a line such as "Robot read 2 messages from Mom" (the name at most 40
  characters), and the voice log only numbers. The assistant's panel lets them go when it closes, or after 2 minutes
  without a question. Robot reads an app only while it is signed with the key it had when you turned it on (it keeps
  that key's fingerprint and the name of the store that installed it, nothing else about the app). Your choices, the
  people you let replies reach without a card (by an id, never a name) and those fingerprints are kept in a small
  settings file on the phone.
- Conversation transcripts (conversation mode, when you start it): Robot writes down a conversation, translates it
  and can summarize it, all on the phone. The audio is never kept; the transcript is kept in Robot's private storage
  until you delete it, and leaves the phone only if you share it or send it to a helper after its card (below). "Tell
  speakers apart" and "Your voice" keep voice fingerprints (lists of numbers, not audio) on the phone.
- Routines, headset and car mode (off until you set them up): your routines, the morning brief's settings, and the
  headsets and cars you add (their Bluetooth name and address, kept so Robot knows them again) stay in Robot's private
  storage. With Today on and the phone unlocked, the brief (and "how's my day") also says your lists' names and how many
  items are left on each, your reminders, and your note's title and first line; they come from memory and are not kept
  anywhere new. On a locked phone the lists and the note are never said, and your private events wait until you unlock. If you pick a messages panel for the car screen (off by default), new messages show there from memory, as
  Settings › Messages allows; they're never saved, and the panel can't send anything. New messages you ask Robot to announce in the headset or the car are read aloud there, from memory, never
  stored.
  Directions (2.0.0, once you choose it for the car screen and allow notification access): while the car screen is up,
  Robot reads your maps app's navigation notification and no other ongoing notification: the maps app you picked in
  car mode, checked by its signing key, or, with none picked, the maps app Robot would open, without that check. It
  takes the next turn's arrow, distance and street, holds them in working memory (RAM) only, shows them on the car
  screen, and lets them go when the notification goes, when you leave the car screen, when you choose something else
  for that slot or when access ends. They are never logged, saved or sent. On a locked phone the turn shows only if
  your maps app marks its notification public. Robot keeps one thing for it: your maps app's package name, once it has
  seen and once it has read its turns, in car mode's settings file, so Settings can say whether the turns reach Robot;
  a restore keeps this phone's own, never the backup's. To pick up where you left off (2.0.0, Settings › Car mode ›
  Pick up where you left off, on by default), when the car disconnects Robot keeps, for that car, in its private
  storage: the package names of the apps that were on the car screen and of the music app that played, two on-or-off
  marks for the route and the music, and the time. Nothing of what you heard or where you went is kept. It goes when
  you end car mode yourself or forget the car, is never logged and never leaves the phone.
- Termux (off until you set it up): your scripts' names and settings stay in Robot's settings, with the Termux you
  trusted (its signing key's fingerprint, version and install time, so Robot notices when it changes). A command Robot
  sends goes to the Termux app on the same phone, which runs it with Termux's own permissions; Robot itself sends
  nothing online for it (what your script or command does, including going online, is yours) except the weekly check
  for a newer Termux (9 below). The output is shown, cleaned of secrets; History never keeps a command. The ADB fixes
  Robot can send through Shizuku (Settings › Advanced › ADB fixes) go to Termux the same way, after your tap.
- Skills (1.1, Settings › Skills): the skills you teach or save, with their names, questions and steps (a step can hold
  a name or the words of a text you chose), are kept in `skills.json` in Robot's private storage, and in a backup if you
  include Skills. Robot's record of each skill's last run (`skills_state.json`: counts and times only) is never in a
  backup, a log, a bug report or sent anywhere, and the words of a skill never go in the voice log. A skill runs on the
  phone, never on a locked phone, and each step shows the card it would show on its own. With Settings › Skills › "Let
  Robot's model pick skills" (on by default), up to 3 of your skills that fit your words are described to Robot's model
  on the phone: each skill's name, a one-line summary of its kinds of steps ("Texts someone, then opens a route.") and
  its questions, never its steps or their fixed values (the person, the words of the text). Skills are never described
  to a helper. How often each model filled each skill right (the last 10 fills, right or wrong) is kept in
  `skills_state.json` too: on the phone, never backed up, logged or sent, and it starts over after a restore. The switch
  itself is kept in `skill_settings.json` and goes into a backup with your skills.
- Skills 1.3 (plans, drafts, sharing, routines as skills). A plan or a skill Robot's model drafts is made on the phone,
  and nothing about it goes online unless you tap a helper's card (13 below). Your routines are also kept as skills in
  `skills.json`, with the routine's steps and its name; `routines.json` stays as it was, so an older Robot still reads
  it. A skill you export is signed with a key made on this phone in Android's Keystore (`robot_skill_signing`, P-256),
  which can sign but can't be copied out of the phone. Its fingerprint is what you show someone to trust. The keys you
  trust, with the names you gave them, are kept in `skill_keys.json`. An exported `.robotskill` file holds the skill's
  steps and your fixed values (Export shows the ones that look personal first), never a connection's address, key or
  token, your helpers, the skill's history or its level; you choose where it is saved, and sharing it is yours. Import
  reads only a file you pick or share to Robot, shows it, and saves each skill off.
- Skills connections (Settings › Skills › Connections, none until you add one). Each connection's
  name, address, operations, your answers to its first-use cards and its switches are kept in `connections.json` in
  Robot's private storage. Its key (a token, a password, a header's value, an ntfy topic or a webhook address that holds
  a secret) is kept apart, encrypted with its own key in your phone's secure hardware (Android Keystore), pasted only in
  a window that screenshots and autofill can't see, and read only just before a request to that connection. Remove
  connection deletes it. What Test reads from your Home Assistant (its devices and services, to pick from) stays in
  memory while that window is open and is never written down. Robot's model is never told an address, an entity, a
  topic or a script's name. The voice log keeps codes only, never an address, an entity, a value or an answer.
- Phone lock (1.1, off until you set it up): your locks, their times, the apps you let stay open, and a check of the
  lock code (not the code; its key is in your phone's secure hardware and never leaves it) stay in Robot's private
  storage. "What happened" lists when locks started and ended and anything Robot noticed, for 30 days, on the phone
  only and never in a backup. To cover apps during a lock, Phone lock uses an Android accessibility service. It receives
  only the event that an app came to the front, which gives it that app's name. It cannot read what is on the screen
  (Android is told it may not retrieve window content), cannot tap or type, and asks for no events at all while no lock
  is on or due within 10 minutes. The app names it sees are used on the phone to decide whether to cover the app; they
  are not written to "What happened" (which holds only the kinds of events, lock ids and numbers) and are not sent. One app first and Daily limit also read Android's usage access to count the time you spend in
  an app; that stays on the phone too (below).
- Backups (1.1, Settings › Back up and restore). Back up now writes one file to the place you choose in Android's file
  picker. The file is encrypted with a passphrase you choose or Robot generates (Argon2id, then AES-256-GCM). Robot
  never keeps the passphrase and never uploads the file: nobody can open it without the passphrase, Robot included. You
  choose what goes in. It can hold your settings (without keys), People, Memory, headset and car mode settings,
  your Today page's order and pinned note, whether the weather line and the lock screen summary are on (the forecast itself is never in a backup), private events (these come back only from a backup you mark as your own: from anyone else's file a restore skips them; they sit inside the backup's encryption, and a vault Robot can't
  open is left out and the backup says so), routines, Phone lock's locks (not the lock code), skills (with them, the public keys you trust for shared skills, and for each MCP server its tool list, your tool choices and pins; no token or key, and these come back only from a backup you mark as your own), notes, History, transcripts, Robot Files (each file as it is,
  with the list of your files and Settings › Files; videos have their own row), your lists (with what waits in the
  journal, and Settings › Lists), your connections (addresses, operations and first-use answers, never a
  key) and, only if you tick them,
  recordings, API keys with Memory's private items and your connections' keys (a Strong passphrase), and your voiceprint (biometric: it comes back only from a backup you
  mark as your own). It never holds the models, the updater's token or the apps Robot trusts. If the place you pick is a
  folder that another app syncs to a cloud, that app uploads the file; it stays encrypted. Restore reads a file you pick
  the same way and checks all of it before it changes anything; restored files are encrypted again under the new phone's
  key, and files from a backup that isn't yours arrive in Inbox. Lists are encrypted again under the new phone's key too;
  someone else's lists arrive beside yours, marked as theirs, without anything that looks like a code or a card number.
  Connections from a backup that isn't yours arrive untested,
  without their first-use answers or keys, and a hand-off waits until you pick its app again. While travel mode is on, Robot Files stays out of
  backups and restores. A monthly reminder, if you turn it on, is a notification on the phone. Android's own backup
  stays off.
- Robot Files (1.1, Settings › Files; on, and empty until you add a file). The files you share to Robot Files, scan,
  file from the panel or save from a transcript are kept in Robot's private storage, each encrypted with its own key,
  sealed by a key in your phone's secure hardware (Android Keystore, AES-256-GCM) that works only while the phone is
  unlocked. The list of your files is encrypted the same way. It holds what Robot read from each file (up to 4,000
  characters of its text, and details such as a merchant, a date or a total) and where the file came from: how it came
  in, the app that shared it when Android confirms which, the time, its size and its SHA-256. Robot keeps a file as it
  came, with its location if it had one. It reads files on the phone, in an isolated process with no permissions, and
  with its own model; nothing about them goes online. Nothing in Robot Files shows or is said on the lock screen. The
  filing rules Robot learns from you ("Esso receipts go under Car") are kept in Memory, encrypted as the rest of it, and
  not kept at all while Memory is off. A file leaves the phone only when you share it, open it with another app or export
  it (5 below), or when you tap a card that sends what Robot read from it to a helper (4 below). Delete removes a file
  after 10 seconds you can undo; Settings › Files › Delete them all removes every file and its key. Copies stay in
  backups you made before. Robot Files never deletes a file by itself: clean-up suggestions are a list for your tap.
- Travel mode (1.1, Settings › Files, off by default). The drawers you choose are out of sight in Robot (Files, the
  panel, History, Memory's filing rules and its Export, the morning brief, notifications) until you confirm with your phone's
  PIN, pattern or password on Android's own screen; Robot never sees what you enter. While it's on, backups and restores
  leave Robot Files out, and History too while it holds answers from your files. Which drawers are hidden is kept in
  Robot's private storage without Robot's own encryption. It's a privacy screen, not encryption: the files stay
  encrypted as before, and anyone who knows your PIN can show them again.
- Lists (Settings › Lists, on, with Shopping and To-do until you make more). Your lists and their
  items are kept in one file in Robot's private storage, encrypted with a key in your phone's secure hardware (Android
  Keystore, AES-256-GCM) that works only while the phone is unlocked, as memory is. Each item keeps who added it and how
  (by voice, typed, on a card, on the widget, by Robot's model, from a note or a backup), when, and its last 8 changes,
  so its details can say "Added by voice while the phone was locked". A removed item is kept hidden for 30 days, for
  Undo, then deleted. Lists never go online. A list leaves the phone only when you tap Share as text on its page, in a
  backup you make (below), or in a helper's card you tap (4 below).
- Adding to a list while the phone is locked (Settings › Lists › "Add to lists while locked", on by default). What you
  add then waits in a small journal, encrypted with a second Keystore key that works while the phone is locked: it
  holds the words you added and your lists' names, so Robot can find the list. It is never read to answer anything, and
  at unlock its items join your lists, marked "Added while the phone was locked", and the journal is emptied. Anyone who
  can talk to your locked phone can add to a list this way; they can't hear or change what is on it. With "Hear and tick
  on the lock screen" on (off by default), your lists are encrypted with the second key instead, so Robot can read them
  aloud and tick items on the lock screen: anyone who can talk to your locked phone can then hear them. That key exists
  only while one of the two switches is on. During a phone lock for someone else, Robot reads and changes no list.
- Your logbook (Settings › Logbook, on, empty until you log something). What you log by voice ("log that I took my
  pills"), when it happened, and a number and unit if you said one are kept in one file in Robot's private storage,
  encrypted with a key in your phone's secure hardware (Android Keystore, AES-256-GCM) that works only while the phone
  is unlocked. Robot counts and answers from it on the phone; it never goes online. What you log while the phone is
  locked ("Add while locked", on by default) waits in a small journal encrypted with a second Keystore key that works
  while locked, and joins your logbook at unlock; questions about your logbook are answered only while the phone is
  unlocked, and during a phone lock for someone else Robot neither adds to it nor reads it. Your logbook leaves the
  phone only when you tap Export as a table on its page (a CSV file saved where you choose). A backup that includes the Logbook holds its entries inside the backup's own
  encryption, never sealed with this phone's key, and a restore seals them again on the phone it lands on.
- The list widget (Robot list, only if you add it to your home screen). It shows one list's open items, with tick
  boxes. Your home-screen app draws it, so that app and Android's widget service receive the text of those items.
  Robot takes the items off the widget when the screen goes off and puts them back when you unlock, unless "Hear and
  tick on the lock screen" is on; if no Robot process is running when the screen goes off, they stay until Robot next
  runs. Robot keeps which list each widget shows by ids only, never a name.
- Today outside the app (the Robot today widget, only if you add it to your home screen; the day summary on the lock
  screen, off until you turn on Settings › Display › "Day summary on the lock screen"; both need Today on). With the
  phone unlocked and the screen on, the widget shows your day in a line: the titles and places of the events in your
  phone's calendars, reminders, timers and to-do count, as Today says it. Your home-screen app draws it, so that app and
  Android's widget service receive that text. A private event is never in it by name: it reads "a private event" and
  its time, with no place. With the screen off or the phone locked (and on a lock screen that holds widgets) the widget
  shows the summary if you turned it on, and "Unlock to see your day." if not. During a phone lock it says "Robot is
  locked." With Today off, it says how to turn Today on and nothing else. The summary is a quiet notice (no sound or
  vibration, shown on the lock screen at every lock level, since it holds only this): counts and times, such as "3
  events today, next at 2:30. 1 reminder today. 2 things on your to-do list." It never holds a title, a place, the words
  of a reminder, a list's name or your note. Private events are not counted or timed in it, however long your phone's
  screen lock waits: if you have any, it says "Private events wait for your unlock." Android, and any app you gave
  notification access, can see a notice. The notice is taken away when you turn the switch or Today off and during a
  phone lock. If Robot's notifications are off, turning the switch on asks Android; if you refuse, the switch stays off
  and says why. Robot redraws them when the screen goes on or off, you unlock, the date, time or time zone changes,
  something Today shows changes, a phone lock starts or ends, and at the day's next event or timer, by an inexact alarm
  that doesn't wake the phone; it doesn't wake your phone every so often to do it. Only Android can ask the widget to
  redraw. With Today off, a screen event costs Robot a look at one file.
- The weather card on Today (off until you turn on Settings › Display › "Weather on Today", with Today on). The
  forecast is fetched only when you tap "Get today's forecast" or "Updated" on Today: never when Today opens, on a
  timer, from the widget or the notice, and never with Today or the weather line off. The request is described in 2
  under "When Robot goes online". Robot keeps the answer, with the name and coordinates of your Home for weather and the
  time it was fetched, in one file in Robot's private storage, outside both kinds of backup Robot makes. Today shows
  it only for today, your Home as it is now and your units; "right now" is said for an hour after the fetch, then
  "Today:". A failed fetch (offline, say) keeps the last forecast. Robot deletes the file when you turn the weather
  line or Today off; changing or clearing your Home leaves it until the next fetch replaces it, and it is never shown for
  another place. Uninstalling Robot deletes it. Your Home for weather itself is in your settings, which a backup can hold
  (the weather line comes back only from a backup you mark as your own).
- Read my day after my morning alarm (Settings › Display, with Today on; off until you turn it on). This is the
  morning brief, started when you turn off an alarm in its hours; turning the switch on keeps the time the brief had,
  and turning it off gives that time back. The brief's rules apply (see the morning brief in 8 under "When Robot goes
  online"): if its card has not been agreed, it shows first. With the phone locked it reads nothing of your day: it
  says "Unlock to hear your day." It goes online by itself only for the weather, only as that card says.
- Robot to Robot (off until you turn it on). Your keys, your pairings and each person's permissions are kept in Robot's
  private storage, encrypted with a key in your phone's secure hardware (Android Keystore). A request waiting for you
  is sealed until you answer it or it runs out, and can be read only while the phone is unlocked. The list of what you
  sent and received keeps the words of a request that came in for 7 days, then codes only, and every entry goes after 30
  days; a shared plan goes 30 days after it ends. A file another Robot sends arrives sealed and is filed once you
  unlock. The connection log (the last 300 events) holds codes and small numbers, never a name, an address or anything
  another Robot sent. A backup can carry your pairings (their names, public keys and push addresses), permissions, blocked
  list and that list's codes, never your keys, sessions, tokens or what's waiting. After a restore, what you'd set to Answer on its own goes
  back to Ask me first, answering while locked is off, and a restored pairing you never use goes after 30 days. A pairing
  code you copy is marked sensitive and leaves the clipboard once it's used, cancelled or expired, or when you leave the
  pairing screen. If you're in another app at that moment, Android won't let Robot check the clipboard, so it goes when
  you come back; if Android has closed Robot by then, it stays until something replaces it.
- What History keeps of your lists. What you say to Robot is kept as you said it ("add oat milk to the shopping list"),
  as for everything you ask, and so are its add replies ("Added oat milk to Shopping."). What Robot reads back from a
  list is not: History keeps "Robot read Shopping: 5 items" for a read, and "Robot answered from your lists" for a check
  or any other answer from your lists, never the items. Once a list has been read in a conversation, every later reply
  in it is kept as that second line too, because Robot's model may repeat the items in its own words. Something that looks like a PIN, a code or a card number is
  never added to a list, and the question that held it is kept as a private placeholder, in the panel and in History,
  never as you said it.
- Timers Robot sets. When Robot sets a timer in your clock app, it keeps when the timer ends, with no label, in two small
  files in its private storage: `robot_timers.json` (since 1.2.3, with how long it was, up to 20), to answer "how much
  time is left on my timer" and, since 2.0.0, "what timers do I have" and "how long is left on it" right after you set one, and `today_timers.json` (up to 10), for Today and its widget. They never leave the phone
  and are not in a backup, Robot's or Android's. The first goes 12 hours after the last timer ends; Today's goes the
  next time Today is shown after its last timer ends, or when "Cancel the timer" reaches your clock app. Both go with
  Settings › History › Delete all, Settings › Memory › Delete all, Start over, and a restore's Replace of History.
  Robot can't see timers set in your clock app. Since 2.0.0 Robot keeps your timers itself by default (Settings ›
  Routines › Robot keeps your timers): `own_timers.json` holds each timer's name, length and end, goes 10 minutes after
  the timer rings, never leaves the phone and is not in a backup; `own_timers_settings.json` holds only whether the
  switch is on and whether Robot has asked about notifications.
- What History keeps of your private events. When "how's my day" or the morning brief says a private event's title, History
  (and so its backups and the model's later context) keeps "a private event" in place of that title. The panel shows
  and says the title at the time. Entries saved before this change are not rewritten.
- Measured speeds and the GPU check (1.1). To show how fast answers start on your phone, Robot keeps numbers only in
  `speeds.txt` (the reading and writing speeds of the last 20 answers per model, with the model file, where it ran and
  the Android build), and the result of its three-question check of the GPU in `gpu_check.txt`, in Robot's private
  storage. Robot reads them to show speeds in Settings › Model and to decide how much of a conversation its model reads
  back on a slow phone. They are never in a backup and never sent.
- Names learned from notifications (off unless you turn on Settings › People › "Learn names from message
  notifications"): who messages you in the one messaging app this works with today (the switch names it): name, address
  and account, never the messages.
- API keys you add for a helper, and the access token you may add for a private update
  repository (Settings › About › Updates › Advanced). They are encrypted with a key that never leaves your phone's secure
  hardware (Android Keystore, AES-GCM), and decrypted only when Robot calls that helper, or GitHub's API for the token.
  Since 1.0.1 a key goes only over https: for an http address with a key, Robot refuses before it connects and says why.
  Since 1.0 a helper's or web search key is also compared, on the phone, with a Termux command about to be sent, so one
  holding it is refused; the update token never is (a command holding a GitHub token is refused by its shape).
- Robot's diagnostic logs (Settings › Voice › Voice log, and Android's log) hold codes and numbers only, never what
  you said or what Robot answered. They stay on the phone; you can copy the Voice log yourself (wake phrases by number)
  or add it to a bug report (below).
- What went online (Settings › Safety & privacy › What went online). On unless you turn it off: a list on the phone of each connection Robot
  made, with when, the server's name, what it was for, what allowed it and how many bytes, kept 30 days unless you pick
  another length. For a web search that includes the site of each result page and each redirect, and a site's name can hint at
  what you looked for; never the rest of the page's address or your words. Robot never sends it. If you tick it in Send
  feedback, your message adds a summary of the last 7 days that names only the servers Robot itself uses; your own servers
  and result pages appear by their kind only.
- "Robot closed unexpectedly." When the app or the assistant panel crashed or stopped responding, Robot reads
  Android's own record of it (the reason, the time, and for a native crash the library names and offsets) when you next
  open it, and offers Send feedback. Nothing is sent unless you send it yourself.
- Model problem reports. When Robot's model fails or crashes, Robot keeps a note of it (codes and numbers: which
  model, where it ran, at which stage, the memory) and the last 10 of them, in Settings › Model. The report you can
  show there adds Robot's version, the phone, its chip as Android names it and its Android build, Android's record of how the model's process ended (for a
  native crash: the signal and the names of the libraries it was in, never memory contents or paths of yours) and the last
  50 voice log events. It stays on the phone; you may copy or share it, and Robot never sends it.
- Feedback (Settings › About › Send feedback). A bug report or an idea you write, with only what you tick added: the
  problem report, the last 60 voice log events, a summary of your settings' switches and levels, the updater's error
  codes, the summary of what went online. Each part has a Preview of exactly what it adds, and none of them holds your conversations or History,
  transcripts, messages or their senders, what Robot remembers, your files, notes, people or contacts, calendar, wake phrases' words,
  helpers' names, addresses or keys, the updater's repository or token, Wi-Fi or Bluetooth names, or where you are. Robot sends nothing: you send the message with
  the app you pick (below), or copy it (the clipboard copy is marked sensitive and cleared after a minute if nothing
  replaced it). The phone number you may set for "Text it" stays on the phone.
  A screenshot goes only if you tap "Add a screenshot" on the report card: of Robot's own page, or of the app behind it,
  from the screenshot Android already gave Robot with "Use screenshot" on (never a new one; it waits for the card in
  Robot's own folder at most 10 minutes, and not while the phone is locked). You crop it and cover parts with solid black
  boxes; it goes as a fresh picture holding no time, place or other details, and nothing of it is kept once the report
  goes or the card closes.
  Send seals the report and its screenshot into one RFB-XXXXXXXX.robotreport file that only Robot's developer can open
  (libsignal's HPKE to the developer's public key; its fingerprint is on the card) and hands it to the app you pick: an
  email app sees the sealed file, the subject "Robot report RFB-…" and the address hey@robot-app.ai, never what's inside.
  The sealed copy waits in Robot's cache for that app at most 24 hours (if your phone is off then, until you next
  unlock it). Copy, Text it, GitHub and "Send as plain text"
  (in the card's menu) take the words only, never the screenshot. Until Robot carries the developer's key, the card
  offers plain text only, with no screenshot.
  Before Send, the card's Hide names and numbers switch replaces long numbers, your contacts' numbers, dates with their
  month, times said in words, emails and addresses (your contacts' too) with [number] and [address], and the names of
  your contacts with [name], in what you said and Robot's answer, and the card shows what will go. Places, and what Robot
  read from your other apps, go as shown, and so do words you typed. Contacts only for now: when People is checked too,
  this line says so. Nothing is sent until you press Send and pick an app.
  Reports you sent (Settings › About) lists each report you handed to an app with Send: its reference, when, its kind and
  the parts ticked, never what it said, and never which app you picked. The last 50 stay in Robot's own storage in
  `reports_sent.json` and are not in a backup. Delete all empties the list.

- Sealed History, Notes and People (1.4): each is sealed in Robot's private storage with its own key in the phone's
  secure hardware (Android Keystore, AES-256-GCM); a second key, which works while the phone is locked, holds only what
  is saved on the lock screen until your next unlock. Copies Robot can't open (the key removed, or damaged) are kept
  whole on the phone, never in a backup, until you delete them. A backup holds the same things as before, inside its own
  passphrase encryption. Robot's log carries codes and counts, never your words.
- Ready answers (1.4): off by default. When someone in People asks when a flight lands or leaves, or when an appointment
  or booking is, Robot reads your phone's calendar and filed tickets in Robot Files on the phone and offers a draft in a
  notification. The question and draft stay in memory at most 30 minutes; nothing is sent until you tap Send, and never
  while the phone is locked. Medical files, memory, notes and History are never read for it. The switch isn't in a backup.
- Wikipedia on this phone (1.4): a copy you download in Settings › Wikipedia on this phone is kept in Robot's own
  storage, with a small file (`wikipedia.json`) saying which copies are there. Neither is in a backup. A question is
  answered from the copy in a part of Robot that has no internet access; the question and the articles it read are not
  saved or logged (the log keeps numbers, check names and error names only). Delete removes the copy. An answer's card links to the
  article online; nothing is fetched until you tap a link, and your browser opens it.
- When did I last (1.4): the answer is made on the phone from your filed receipts and bills, your calendar (the last 3
  years) and your notes. Nothing is sent, and your words, titles and dates are not logged. A locked phone reads none of it.
- Undo and change (1.4): Robot remembers its last action for 2 minutes, in memory only. It is never written to a file or a
  log (the log gets the kind only), and it is gone when Robot restarts.
- Questions kept for when there's signal (1.4): the question's words, its search words, its language, when you asked, and
  once it comes, the answer, are kept in one file (`later.enc`) sealed with a key in the phone's secure hardware that
  needs the phone unlocked. It is not in a backup. At most 5 wait, each for at most 24 hours; an answer you've been shown or
  a question you cancel is deleted. The voice log keeps codes only (kept, ran, expired, cancelled), never the words.
- Add a step by voice (1.4): your words are matched to your connections' steps on the phone, and the step is saved only
  when you say yes. Nothing is sent when you add it.
- Step by step (1.4): while the steps are open it listens for "next", "back", "again", "stop" and a question about the
  page without "hey robot", until you say stop, leave it, a call or car mode starts, or 30 minutes pass without a
  word. A microphone mark shows only while it listens. Audio is not saved and nothing leaves the phone.
- Read it to me (1.4): reads an article, a note or a PDF on the phone in Robot's voice and sends nothing. Its
  notification shows Robot's own words, never the text being read.
- Reminders for a moment (1.4): kept on the phone with your routines and in a backup; restored only from a backup
  marked as yours.
- Report a problem (1.4): seals your report and its screenshot into one file only Robot's developer can open, and
  hands it to the app you pick. Nothing is sent until you send it there.
- Ask about your screenshots (1.4): off by default. While the phone charges, Robot's model reads the new screenshots in
  your screenshots folders on the phone and keeps a short note of each (the app or kind, what it shows, the names, dates
  and numbers), never over the network. A screenshot that looks like it holds a code, a password or a card number is
  skipped whole; only that it's there and its date are kept. No rule catches everything. The notes are sealed with a
  key in the phone's secure hardware (they are added while locked, and open only unlocked), are not in a backup, and are
  deleted when you delete the index or switch it off. An answer is not kept in History or a bug report, and never goes
  to a helper. The voice log keeps counts only.

## When Robot goes online, and what is sent

1. Downloading a model or a voice, when you tap Download (Settings › Model, Voice or Conversation, or the search model
   in Settings › Memory, which waits for Wi-Fi unless you turn on "Download on mobile data"). The files come
   from Hugging Face (huggingface.co and its download servers), and the fast translation engine's from Mozilla's
   storage (storage.googleapis.com), through Android's download manager; a copy of Wikipedia you choose in Settings › Wikipedia on this phone comes from Kiwix
   (download.kiwix.org and its mirrors), on Wi-Fi only, and is checked against its fingerprint the same way. For a copy of Wikipedia Robot asks each hop of the address (a HEAD request, no body) and downloads from the mirror it names. Kiwix sees your IP address, the file you chose and Robot's name and version, nothing about you, your questions or your phone; each address asked is listed in What went online They see your IP address and the request, whose
   User-Agent names only Robot and its version ("Robot/1.1.0"). Nothing you say or type is sent. Before a download over
   200 MB Robot asks whether to wait for Wi-Fi or download anyway. Robot checks every file against a fingerprint
   (SHA-256) before using it.
2. The weather, when you ask about it, or tap Today's weather card. Robot sends the place you named, or your approximate position (rounded to two
   decimals, about 1 km), to Open-Meteo (api.open-meteo.com and geocoding-api.open-meteo.com). Saving a "Home for
   weather" in Settings sends the place name you typed, once, to look it up. Open-Meteo says it keeps server logs, which
   can include coordinates, for up to 90 days. Robot never uses your precise or background location. Today's weather
   card sends the Home for weather you saved in Settings (two decimals), once per tap, to api.open-meteo.com over
   https, with no location permission and "Robot" as the User-Agent; each request is a "weather" row, marked tap, in
   What went online.
3. The nearest place ("directions to the nearest pharmacy"), only if you allow it: Robot asks the first time by
   default (Settings › Actions › Find the nearest place online). It sends the kind of place (a few words, never an
   address, a phone number or an email) and your area (about 1 km) to OpenStreetMap's Nominatim server
   (nominatim.openstreetmap.org), or to the Nominatim server you choose in Settings › Actions › Search server. The card
   names the server before anything goes. You can choose Never.
4. Helpers, only if you ask for one, tell Robot to always ask it for a kind of question (kept in Memory, where you can
   change or delete it), or let Robot check a hard question with it (Settings › Helpers): a paid AI
   service with your own API key, or a model on your own computer:
   - With your own API key, Robot sends your question and the part of the conversation it shows you it will send to
     that company's API. That can include screen text or a photo you attached; personal content goes only with your tap
     unless you change that in Settings › Safety & privacy. The company handles it under its own terms and privacy
     policy, and you pay it directly. If you let the helper search the web, that company's search does that.
   - With a key or your own server, the first message of each conversation with a helper, and of a summary sent to one,
     also carries today's date and, when Robot knows it, your country: the Phone region in Settings › People, notes and
     calendar, or else the country of your SIM card, your mobile network or your language setting. The country only,
     never a town or a position.
   - Which AI service you use is your choice, and that company's own privacy policy covers what it receives. Read it
     before you add your key.
   - What Robot remembers goes to a helper only on a card that lists it and only with your tap, unless you choose
     Settings › Memory › "Share memory with helpers: With helpers I trust"; private items never go. Your messages go to a
     helper only on a card that lists them, with your tap, whatever you trust; a question Robot sends by itself goes
     without them. The same holds for the other helpers (any company's API, or a server on your network), each under that
     company's terms, or on your own server.
   - A conversation's summary goes to a helper only after its card shows what will be sent and you tap.
   - What Robot found in or read from your files (1.1) goes to a helper only on a card that lists it, with your tap,
     whatever you trust. A medical file, an ID, or a file that holds a password, a code or a card number is private:
     Robot shows its answer on the screen only, never reads it aloud, keeps a placeholder in History, and never sends it
     to a helper. A file you attach to a question in the panel gets the same treatment when it holds one of those, or
     enough of a medical file's or an ID's words. Robot goes by the words it can read, so it can miss one.
   - What Robot read back from your lists in a conversation goes to a helper only on a card that
     lists it, with your tap, whatever you trust, as for your files.
   - Without a key, the button that opens the service's own app only fills in that app (and may put your question on
     the clipboard); you press Send there.
5. Other apps you hand things to (your messaging app, your email app, your SMS or calendar app, your maps app, an AI service's
   own app). Robot fills in a draft or opens a route; that app sends something only when you tap Send, under its own
   policy.
   A reply to a message (Settings › Messages) is the exception you choose: Robot shows it on a card and, after you tap
   Send (or, for someone you chose in People, after 3 seconds in which you can say "stop"), hands your words to that
   app's own reply action, as Android Auto and watches do; the app sends them to that conversation, under its own policy
   (an SMS may cost what your carrier charges). With "Open the chat with my reply; I press Send" Robot never sends. "Mark
   as read", if you choose it, lets the app tell the sender you read the message. This
   is also how feedback leaves (Settings › About › Send feedback): Share hands the message to the app you pick in
   Android's share sheet (your SMS or messaging app…), "Text it" opens your SMS app with the number you set, and "Open a GitHub
   issue" opens GitHub's new issue page in your browser with the message filled in. The message is part of the page's
   address, so GitHub receives it as soon as the page opens, whether or not you submit the issue, and handles it under
   its own privacy statement. Saying "report a bug" or "I have an idea" only opens Send feedback.
   Robot Files (1.1) works the same way: Share and Open with another app hand that app a copy of the file, and Export
   (the tax pack, the expense report) writes copies and a table of their details to a folder you pick. These copies
   aren't encrypted. With Settings › Files › "Strip location from photos I send" (on by default), a photo goes without
   its location and other details; a video, or a picture Robot can't re-encode, asks before it goes as it is; other files
   go as they are. Robot deletes its own temporary copy when you come back to Robot, when the screen goes off or after 15
   minutes; the other app, or whatever syncs the folder you picked, may keep its copy.
6. Checking for updates (Settings › About › Updates): once a day while "Check for updates automatically" is on (the
   default), and when you tap Check now. Robot asks GitHub (api.github.com) for the newest releases of Robot's repository,
   or of the one you set in Advanced, and downloads an update through api.github.com from GitHub's servers
   (objects.githubusercontent.com, release-assets.githubusercontent.com, or github.com if GitHub sends it there) when you
   tap Download, or by itself on Wi-Fi if "Download updates on Wi-Fi" is on (the default). To GitHub: your IP address and
   Robot's version in the request ("Robot/1.1.0"); nothing else is sent. An access token, if you add one, goes to
   api.github.com only. GitHub handles the requests under its own privacy statement. Turn the automatic check off and
   Robot asks GitHub only when you tap Check now (and downloads only when you tap Download). In 1.0.x, Android refused
   to schedule the daily check and the download on Wi-Fi, so they never ran by themselves; 1.1 declares the permission
   they need (Network state, below).

7. Web search, only after you set it up (Settings › Web search, off by default) and agree to what it sends, and
   then only when you ask, or when Robot's model calls for current facts and your settings allow it. Robot sends your
   search words (with the question's language, the safe-search level and, for Brave, Kagi and Mojeek, your key) to the
   one service you chose: your own SearXNG, Brave Search, Kagi, Mojeek, a public SearXNG (one of a short list Robot
   shows, or one you type), DuckDuckGo's Instant Answers (1.0: short answers only; no page is read) or Wikipedia. With Encyclopedia
   lookups on (the default), a who, what or where question's words also go to Wikipedia, and with Book lookups on (off by
   default) a question about books also goes to Open Library; the search's card and its "Sent to" line name each of them.
   Robot's requests to these services name Robot and its contact address (hey@robot-app.ai), the same for everyone,
   never you or your phone. To answer, it may open up to
   5 of the result pages from the phone (3 by default; Settings › Web search › Pages per answer), like a browser without cookies: those sites see your IP address. What Robot
   remembers is never sent to a search service, and after a message every search waits for your tap. The service
   handles your words under its own policy (Brave says it keeps searches for up to 90 days). History keeps your words,
   the answer and the sources' domains, never the pages. Settings › Web search lists each service and engine with a
   privacy level (High, Medium or Low) made from its own policy. In 1.0.x, one of Robot's checks on the words failed on
   phones, so every web search stopped before anything was sent; 1.1 fixes the check, and what a search sends didn't
   change.

   A search in your browser (1.0, nothing to set up): when you say "search DuckDuckGo for …" or « cherche sur
   Startpage … », Robot opens your browser at that engine's own search page with your words (Startpage by default:
   Startpage, DuckDuckGo, Brave Search, Mojeek, Qwant, Ecosia, Google or Bing). Robot itself sends nothing and never sees
   the results: your browser sends your words, with its cookies, to the engine, which handles them under its own policy
   (Google and Bing keep searches with your IP address and use them for ads). When Robot's model wrote the words ("look
   it up on Google"), they pass the same check as a web search and a card shows them before anything opens; never on
   the lock screen.
8. The morning brief and routines go online only for the weather (Open-Meteo, as in 2) and a nearest-place step
   (Nominatim, as in 3), when a routine or the brief includes it; a routine's card names the service, and one that runs
   by itself goes online only while "Routines may go online by themselves" is on. A routine never searches the web,
   runs Termux or asks a helper.
9. Checking for Termux updates (Settings › Termux › "Check for Termux updates"): once Termux is set up (on by
   default then; the set-up says so), once a week, and when you tap Check now. Robot asks two addresses and nothing
   else, over HTTPS: GitHub (api.github.com) for Termux's newest releases, without any token, and F-Droid (f-droid.org)
   for Termux's entry. Each sees your IP address and Robot's version in the request ("Robot/1.1.0"), no cookie and
   nothing about you; the answers are compared on the phone with the Termux you have. Robot never downloads or installs
   Termux or any other app: it tells you to update from your F-Droid app. GitHub and F-Droid handle the requests under
   their own policies. Turn the switch off and Robot doesn't ask. In 1.0.x, Android refused to schedule this weekly
   check, so it ran only when you tapped Check now; 1.1 fixes that.

10. The Support page (Settings › About › Support Robot, 1.1). Opening it makes no network call. The crypto
    addresses are text on the page, with Copy and a QR code Robot draws on the phone; Robot never sends anything about
    a payment and never learns whether you paid.
11. Skills connections, only after you set one up in Settings › Skills › Connections, and then
    only when you tap Test or a skill you run reaches that step. Never on a locked phone and never from a routine. The
    first time a skill reaches a new address, a card names it and asks: Allow for this connection, Just this time, or
    No, and only a tap answers it. What goes, and where:
    - Home Assistant: the service, the entities and the values the step's card shows, with your token, to your own
      server's address. Test reads its devices and services into memory only. After a change Robot may ask your server
      once more, 2 s later, whether it happened.
    - ntfy: the notification's words (and its title and priority) to your topic, on the server you typed.
    - A webhook: exactly the request you declared, with the values the card shows, to the address you typed. Test only
      opens the server's front page, with no key and nothing of yours.
    - A routing server you run, for a travel time: where you are, rounded to about 1 km, and the place you saved as Home
      or Work in Settings › Car mode. Test sends two points near your Home, never where you are. The first-use card says
      so. Your location goes over plain http only to your server's Tailscale address.
    - An app hand-off: the words and address you set, to the app you picked, from the open panel. Nothing leaves the
      phone until you send it there yourself.
    - A typed Termux script: its values to Termux on the phone, as for any of your scripts (Robot can't see what the
      script then does).
    Anything with a key goes only over https, with a certificate Android trusts, and only to the address it was saved
    for; plain http is only for your own network with nothing secret. Each request names Robot ("Robot") and nothing
    about you; your server sees your IP address. Robot never follows a redirect. What your server, your ntfy server or
    your webhook's service does with a request is under its own terms, or yours if you run it.
12. News on Today, only after you add a feed (there are none to start, and Today's News setting shows how to find
    feeds you'd like). Robot then fetches the feeds you added, at most five, once a day by default: from 5:30 in the
    morning, on Wi-Fi, not in Battery Saver. A morning the phone can't fetch is caught up once, when it can (back on
    Wi-Fi, or when you open Today), never before 5:30. You can choose "When I open Today" (at most once an hour) or
    "Only when I ask" instead, and tapping the line's time fetches them then, on any network. Neither the daily fetch
    nor an open uses mobile data unless you turn on "Use mobile data for news" in Today's News setting (off to start). With Today off, or with no feeds, nothing is fetched. Adding a feed fetches the address
    you typed, and the feed its page names if it's a page. Each feed's server sees your IP address, the time and the
    request: https (plain http only to your own network; an address carrying a token goes only over https with a valid
    certificate, so the token is never sent in the clear, except to a server on the phone itself, which Today's News
    setting marks "Not encrypted (on this phone)"), no cookies, no referrer, and the same user agent a common phone browser sends (Chrome on
    Android's), which doesn't name Robot. Sent directly, a request also carries the tags that server gave last time
    (If-None-Match, If-Modified-Since) so an unchanged feed isn't sent again; they never go to another server, or
    through Tor. At most 512 KB and 15 seconds a feed, all of it. A feed on your own server (a feed reader there, so the
    publishers see your server and not your phone) may be on your own network. That means a private address on
    whichever Wi-Fi you're on: on someone else's, a plain http address can be another device, and Today's News setting
    says so under such a feed. A feed's request goes either all to your network or all to the internet, never from
    one to the other; an address on the internet typed as a number isn't taken; and adding a site's page follows the
    feed it names only if that feed is of the page's kind, so a page on the internet can't send the phone to your
    network. A feed address carrying a token (in its query, or a random-looking part of its path) is kept encrypted on
    the phone, shown masked, and left out of logs, History, the backup and anything Robot's model reads; a headline
    whose link holds it is dropped (after a restore, Today's News setting asks you to add it again). With "Only through Tor" chosen, every feed goes through Tor,
    each server on its own circuit, so the servers see a Tor exit instead of your IP address, except a feed on your
    own network, which Tor can't reach: it goes directly, and Today's News setting says so. Tor runs only while
    Robot to Robot is on; while it can't connect, nothing is fetched, never directly instead. The feeds are read on
    the phone in a separate process with no network access and none of your data. The headlines are kept for 7 days
    in storage that's never backed up, and a removed feed's headlines are deleted at once; tapping one opens it in
    your browser. The spoken brief says them on a locked phone only at "Everything", otherwise once you unlock, and
    never during someone else's phone lock. A brief or an answer that read the headlines is kept in History like any
    other, and History is in Robot's backup. Your feeds and how often they're fetched go in a backup with Today's
    settings; restoring someone else's backup adds no feeds and never fetches more often. Each fetch is listed in
    What went online, under News.

13. MCP servers (1.3), only ones you add in Settings › Skills › Connections › MCP server, and only on your home network,
    at a Tailscale address, or on this phone with a token. Robot refuses a public internet address when you add it, on
    every call and on the connection itself, even https, and never reaches one. Robot asks the server for its list of
    tools when you tap Test, and sends a tool's call when a skill or a card you answered runs it: the tool's name and
    the arguments the card showed (at most 1,200 characters; longer is refused, not cut), with your token as a bearer
    key if you set one, and Robot's name and nothing about you. A token is kept encrypted and goes only to that
    server's address, and only over https with a valid certificate; the one exception is a server on this phone,
    which the page marks "Not encrypted (on this phone)" and which needs a token. The server's reply is kept as information, cut to 1,500 characters, and never
    becomes an instruction; a link in it is never followed; a broken connection is never resent by itself. The server's
    descriptions of its tools are shown to you in a grey box and are never given to a model. A tool stays off until you
    turn it on, and turns off again if the server changes it. Never on a locked phone and never from a routine. What
    your server does with a request is yours, or its maker's terms. Robot's backup holds the connection without its
    token, which goes in only if you tick Keys and private codes. Your tools' choices and the keys you trust go in with
    your skills and come back only from a backup you mark as your own; a server's tool choices come back with that server.
14. Planning or drafting with a helper (1.3), only when you tap "Let <helper> plan it" or "Draft with <helper>" on a
    card, or accept Robot's offer when the phone's model can't do it. A card shows exactly what would go, the helper's
    name and its cost against today's budget; nothing goes until you tap Send, a spoken yes is told to tap, and in car
    mode the card waits until you stop. What goes: one fixed instruction, Robot's list of tools that are on (names,
    one-line descriptions and parameters, the same for everyone), today's date and time and your language, and your
    words this turn. Your connections' operation titles go only if the helper is trusted with personal content, and
    never for a draft made after a web page, a message or your screen. Never your contacts, calendar, notes, other
    skills' steps, the conversation or what Robot read. The helper's reply is checked on the phone and runs only behind
    the plan card or the draft card, after your tap. It counts against the helpers' daily budget, and the helper's own
    policy applies to what it receives. Never sent on a locked phone: Robot asks you to unlock first.

15. Summarizing a web page (1.4), each time you ask, or share a link with Robot and ask for a summary; a link taken from
    your screen waits for a tap on a card first. Robot requests the page from its own site, from the phone, so that site
    sees your IP address; no search service is asked. The summary is made on the phone and the page's text is not saved.
    Only when the phone's model can't make the summary (it isn't ready, or it failed), and not in Car mode or hands-free,
    Robot may offer a helper you added. An instruction, the site's name (never the page's full address) and up to 40,000
    characters of the page's text go to that helper only after you tap Send on a card that shows them, and the helper's
    own policy applies to them.

16. A helper searching the web through Robot (1.4; Settings › Web search › Helpers and history, "Let helpers use
    Robot's search", on by default for a helper that can't search itself, and only while web search is set up and you
    agreed to it, as in 7). When a helper you asked wants current facts, it calls Robot's search. The search words the
    helper wrote go to your search service, once per answer, after the first-search card and under the checks your own
    searches have; with "Card when a helper asks Robot to do something" on, a card shows the words first. As in 7,
    Robot may read the result pages from the phone, so those sites see your IP address. Back to the helper go up to 2 of
    the search service's short answers, up to 5 results (title, address, snippet) and up to 6 page passages, each
    answer, snippet or passage cut to 1,200 characters. That web text is then the helper's company's to handle under its
    own policy. Nothing from memory or notes is ever sent, and your conversation is not part of the search.

17. Questions kept for when there's signal (1.4): up to 5 are kept on the phone, each for up to 24 hours. When you're
    back online one search runs, as in 7, and Robot deletes its copy once you've seen the answer.

Robot to Robot, off until you turn it on (Settings › Robot to Robot). Your Robot and the Robots of people you pair with
can ask each other things, end-to-end encrypted, with no Robot server in between. While it's on, Robot stays reachable and
connects to those Robots without you starting anything, so it can deliver requests and answer the ones you set to Answer on
its own, also while the phone is locked unless you turn that off. Nothing reaches me. You pick a mode each time you pair:
in Anonymous, Tor carries everything, and it's slower and uses more battery; in Private, phones on the same network talk directly, and a push server
wakes the other phone. What each sees:

- The person you paired with: what you send them and your mode; in Private, your current addresses on a shared network.
  In a group plan, the other members see at most the name you paired under, once you've said yes; on an Anonymous
  pairing, no name. Anyone who's out or hasn't answered is only a count. The person who organized it sees who said what.
- The receiving Robot's push server, and the push app on that phone: that phone's address, when each request arrives and its
  padded size, and the push address given to that person; the sender's address in Private, a Tor exit's in Anonymous.
  Never what's in it, names, keys or which Robot sent it.
- Tor's first relay: your address and that you use Tor. The other relays can't link you to the other Robot.
- Your Wi-Fi network, in Private on a shared network: the two phones' local addresses talking on a port, sizes and times.
- Someone with an old pairing code: nothing. A spent or expired code gets no reply.

Some networks block Tor, so Settings › Robot to Robot › Tor bridges (Off by default) lets Tor start from a bridge instead
of a public relay. What each sees:

- Off: Tor connects as it always does. Your network can see that you use Tor; Tor's first relay sees your IP address.
- Snowflake: a volunteer's proxy sees your IP address and that you use Snowflake. Your first contact reaches the Tor
  Project's broker through a large web service (CDN77), which sees your IP address; the broker receives an offer that
  holds your address, and the Tor Project says it doesn't record it. A few public STUN servers, listed in the bridge
  line, see your IP address too: they tell your phone its own public address.
- Built-in obfs4, or a bridge of your own: the bridge sees your IP address and that you use Tor, as a first relay does.
  Your network sees only random-looking bytes.
- A bridge of your own at an address on your home network (1.4): Robot reaches it only over Wi-Fi, Ethernet or a VPN that reaches it, and sends nothing to it over mobile data. While such a bridge, or a bridge line Robot can't read for sure, is saved, a relay inside Robot, on the phone only, carries Tor's connection to every saved bridge except Snowflake ones (your Snowflake lines aren't used beside it). It lets Tor through only to where your saved lines lead, and nothing for a line it can't read for sure; it keeps nothing; and the bridge Tor uses sees your IP address, as any bridge does. When you remove or change those lines, or choose another kind of bridge, the relay stops with Tor: at once while Tor is still connecting, within half a minute while Robot to Robot's screens are open, otherwise the next time Robot uses Tor.
- Automatic: Tor on its own first, so your network can see Tor being tried; then Snowflake, the built-in obfs4 bridges,
  and last meek, where a large web service (CDN77) sees your IP address and that you use meek.

None of them sees whom you reach or what your Robot sends: that stays inside Tor and Robot's own encryption.

With a bridge in use, its helper program (lyrebird) listens on a network port that only apps on your phone can reach. Another
app on your phone that's allowed the network could find that port, and so learn that you use a Tor bridge, and could send
its own traffic out through the bridge, which Android would then count as Robot's. It never sees what Robot sends.

Nothing else goes online. You can turn off Robot's Network permission in GrapheneOS: everything on the phone keeps
working, and the online features above say they can't connect. Since 1.4.1 that also stops Tor for Robot to Robot, even one that is up, and keeps one that is starting from coming up; when you turn it back on, Robot publishes your onion address again.

## Permissions, and why

Robot asks for the ones you can refuse only when you turn a feature on or tap Allow in the setup guide. The alarm and
network permissions are granted at install; GrapheneOS lets you turn the network off for Robot.

- Microphone: wake words and speech.
- Contacts: "text Mom", "what's Alex's number".
- Calendar: "what's on tomorrow", "add lunch with Sam on Friday".
- Approximate location: the weather "here", the nearest place, and a travel time step of a skill.
- Nearby devices (Bluetooth, asked for only from Settings › Headset or Car mode): to answer your headset's voice
  button and know your car when it connects. It doesn't allow scanning for devices.
- Phone calls (optional, asked for from Settings › Car mode › Calls, or from a phone lock's People row in 1.1): in car
  mode, to call after you said yes to the number Robot read back; during a phone lock, to call one of the People that
  lock lets you call when you tap Call on the call card, since the lock covers the dialer. Never an emergency number:
  during a lock, Robot opens the phone's own emergency dialer with it, which the lock never covers, and you tap Call
  there. Without the permission, every call opens the dialer and you tap Call there.
- Do Not Disturb access (optional, Settings › Car mode): only to switch Robot's own "Driving (Robot)" rule.
- Write secure settings (optional, and only if you grant it yourself with adb or Shizuku, in Settings › Advanced › ADB
  fixes): so Robot can keep its own recognizer set as your digital assistant after a restart. It changes that one setting
  and nothing else.
- Run commands in Termux (asked for only from Settings › Termux): so Robot can send the commands you approve to
  Termux.
- Photos and videos (or only the ones you pick): finding large files to free space. Deleting one always asks you
  again, in Android's own window.
- Notifications (Robot's own): that Android turned Robot off as the assistant after a restart or an update, a model
  problem, an update that is available or ready, and the one that shows while a conversation is transcribed or a
  routine speaks, what a routine left for you to tap, and a monthly backup reminder if you turn it on. With Phone lock: a
  warning before a lock starts and a quiet notice while one is on. With car mode: a notice while it's on, and "Car
  connected" when Android didn't let it start by itself. With Robot Files: what was filed in the background, or a batch
  waiting for you to say yes. With a skill: its next step after an app opens. With Robot to Robot: what's waiting from
  the people you've paired with. With Today's lock screen switch on: the quiet day summary (counts and times only).
- Exact alarms (at install): one alarm 3 minutes after the phone restarts (or Robot updates), and one a minute after
  Robot's assistant service stops, to check that Robot is still your digital assistant and tell you if Android turned it
  off; with Phone lock, one alarm for the next lock's
  warning, start or end; with routines, one alarm for the next routine's time; with Today's widget or summary showing, one inexact alarm, that doesn't wake the phone, at the day's next event, timer or midnight (not an exact alarm); and, while a temporary copy of a file you
  shared is out, one alarm to delete it after 15 minutes. The timers and alarms you ask for are set by your
  Clock app, which Robot only asks (the "set an alarm" permission); Robot keeps no alarm of its own for them.
- Audio settings (at install, no prompt): to route Robot's listening and speaking to your headset or your car.
- Start at boot (at install, no prompt): the assistant check above, and to set routines' and Phone lock's alarms again
  after a restart.
- Foreground service, with microphone and media playback (at install, no prompt): so Android lets a conversation keep
  transcribing, and a routine keep speaking, with their notification showing.
- Keep awake (at install, no prompt): so the phone doesn't go to sleep partway through transcribing a conversation or a
  routine speaking.
- Robot's own signature permission (`INTERNAL`): keeps Robot's processes and its recognizer closed to other apps, which
  go through Android. It gives Robot nothing new.
- Usage access (optional, in Android's settings): which apps use the most space, and, when you ask Robot to free up
  memory, which apps you used in the last few hours (read on the phone, for that answer only). With Phone lock's One
  app first or Daily limit (1.1), the time you spend in the app you chose and today's screen time, counted on the phone;
  only the running totals of minutes are kept, in Phone lock's own file, and nothing is sent.
- Accessibility access (optional, 1.1, Settings › Phone lock): so Phone lock can see which app comes to the front. It
  never reads the screen or taps anything. Android calls this a restricted setting for an app installed from a file,
  and says Robot can "view and control the screen" in its standard wording for every app with this access. Turn it off
  in Android's settings and Phone lock stops.
- Notification access (optional): learning names from your messaging app, reading your messages from the apps you turn on in
  Settings › Messages (no other app's notifications are read), and, while the car screen is up, the name of the app that's
  playing with its title and artist, so the music tile can show them, and, with car mode's Directions chosen, your maps app's next turn (above). Those are shown on that screen only, and never logged,
  saved or sent. Without this access the tile asks only your own music app. In 1.4, with "Real-time" allowed in
  Robot's notification access page, the car screen's Directions panel shows your maps app's
  next turn as one line: while car mode is on, Robot keeps the title and text of that app's navigation notification, one line in
  memory, and drops it when the turn changes, and within 15 seconds of car mode ending or of you turning Real-time off.
  Every other app's notification, and any from a work profile, is dropped by its app and kind, unread; so are other
  apps' ongoing notifications in the parts that read messages and missed notifications. The line is shown only: never
  logged, saved or sent.
- Network (at install): the online features above.
- Network state (at install, 1.1): lets an app see whether the phone is online. Android requires it before a scheduled
  job can wait for the network, as the daily update check, the download on Wi-Fi and Termux's weekly check do. Robot
  uses it for those jobs and for three things more:
  - Before a skill reaches a connection on your home network, Robot checks only whether the phone is on Wi-Fi, Ethernet
    or a VPN, so it can say "Robot can't reach your Home Assistant off your home network." instead of trying.
  - Downloads wait while you roam (1.4). Every file Robot downloads (models, voices, the translation pack, the search
    model, Wikipedia) tells Android not to use a roaming network, even with "Download on mobile data" on. Android holds
    such a download, and while it is held Robot asks whether the network now is roaming, only to write "waiting until
    the phone isn't roaming" on that screen instead of a bare wait. The answer is a yes or no, used for that line and
    not logged, kept or sent. Whether a download waits for Wi-Fi is not read by Robot at all: "Wait for Wi-Fi" asks
    Android to hold the download until a network that isn't metered.
  - Robot to Robot (1.4). The part of Robot that pairs with another phone asks Android which networks the phone is on
    (Wi-Fi, Ethernet, a VPN, mobile data) and the phone's own addresses on them, and is told when the network changes.
    It listens for the other phone only on Wi-Fi, Ethernet or a VPN, never on mobile data. These addresses are the
    only network addresses Robot reads, and they leave the phone in one case: in a Private pairing, your current
    addresses on a shared network go to the person you paired with (Robot to Robot, below). Nothing is logged or kept.
  Robot never reads the network's name. Apart from Robot to Robot, it reads no address, and nothing about the
  network leaves the phone.
- Biometric prompt (at install, 1.1): so travel mode can ask for your PIN, pattern or password on Android's own confirm
  screen. Robot accepts only those there, never a fingerprint or face, and never sees what you enter.
- Hide overlay windows (at install, no prompt): so the sheet Robot opens to listen hides other apps' floating windows while it
  is up, and nothing can be drawn over what you say or tap. Robot reads nothing with it.
- Install unknown apps (optional, in Android's settings, which Settings › About › Updates opens): so Robot can install its own
  updates. It installs nothing else. "Install updates without asking" (off by default) uses a permission granted at
  install that lets Robot ask Android to skip its confirmation for Robot's own update.

1.4 adds no permission to the manifest. Ask about your screenshots asks for access to your photos, only when you switch it on.

## Children

Robot is not made for children.

## Changes and contact

Changes to this policy are listed in the release notes and in this file's history. Questions: hey@robot-app.ai.
