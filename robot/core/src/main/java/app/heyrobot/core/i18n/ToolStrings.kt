// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.i18n

// WP1's catalog: the actions' cards: Tools.kt's ToolName titles, descriptions (the card's summary, an infinitive in
// French), confirm labels and invalid-call reasons, BrowserActions.kt, and the results ToolExecutor, WebTool,
// BrowserSearchTool and CallPlacer give (the card's line in the reply language; the model reads their English)
// Ids start with "tool."; the area is "cards". Québec French (tu), the glossary's words.

object ToolStrings : Strings("tool", area = "cards") {
    // ToolName titles (Settings › Actions, Safety & privacy's lock-screen list, "… are turned off").
    val titleSetTimer = s("title_set_timer", "Timers", "Minuteries")
    val titleSetAlarm = s("title_set_alarm", "Alarms", "Alarmes")
    val titleOpenApp = s("title_open_app", "Open apps", "Ouvrir des applis")
    val titleMapsSearch = s("title_maps_search", "Maps search", "Recherche sur la carte")
    val titleMapsNavigate = s("title_maps_navigate", "Maps directions", "Itinéraires")
    val titleFlashlight = s("title_flashlight", "Flashlight", "Lampe de poche")
    val titleSendText = s("title_send_text", "Texts", "Textos")
    val titleDraftEmail = s("title_draft_email", "Email drafts", "Brouillons de courriel")
    val titleLookupContact = s("title_lookup_contact", "Contact lookups", "Recherches de contacts")
    val titleCall = s("title_call", "Calls", "Appels")
    val titleAddNote = s("title_add_note", "New notes", "Nouvelles notes")
    val titleFindNotes = s("title_find_notes", "Note searches", "Recherches de notes")
    val titleAddEvent = s("title_add_event", "New events", "Nouveaux événements")
    val titleReadCalendar = s("title_read_calendar", "Calendar lookups", "Consultations de l'agenda")
    val titleWeather = s("title_weather", "Weather lookups", "Consultations de la météo")
    val titlePhoneStatus = s("title_phone_status", "Phone status checks", "Vérifications de l'état du téléphone")
    val titleFreeMemory = s("title_free_memory", "Memory clean-ups", "Libération de mémoire")
    val titleFreeStorage = s("title_free_storage", "Storage clean-ups", "Libération d'espace de stockage")
    val titleWebSearch = s("title_web_search", "Web searches", "Recherches web")
    val titleBrowserSearch = s("title_browser_search", "Searches in your browser", "Recherches dans ton navigateur")
    val titleAskClaude = s("title_ask_claude", "Ask a helper", "Demander à une IA externe")
    val titleTermuxScript = s("title_termux_script", "Your Termux scripts", "Tes scripts Termux")
    val titleTermuxCommand = s("title_termux_command", "Termux commands", "Commandes Termux")
    // 1.4, Robot Files (F9): the model's two read tools (internal: Settings › Files governs them).
    val titleFindFiles = s("title_find_files", "File searches", "Recherches de fichiers")
    val titleReadFile = s("title_read_file", "Questions about a file", "Questions sur un fichier")
    // 1.5, Robot to Robot (L7): asking a paired person's Robot (internal: Settings › Robot to Robot governs it).
    val titleAskRobot = s("title_ask_robot", "Requests to other Robots", "Demandes à d'autres Robots")

    // Action summaries: what a card does (light Markdown: the person or title in bold, the calendar in italics).
    val learned = s("learned", "{what} · name not confirmed", "{what} · nom non confirmé")
    val setTimer = s("set_timer", "Set a timer for {duration}", "Régler une minuterie de {duration}")
    val setAlarm = s("set_alarm", "Set an alarm for {time}", "Régler une alarme pour {time}")
    val openApp = s("open_app", "Open {appName}", "Ouvrir {appName}")
    val mapsSearch = s("maps_search", "Search Organic Maps for “{query}”", "Chercher « {query} » dans Organic Maps")
    val mapsNavigate = s("maps_navigate", "Search Organic Maps for “{query}”, then tap Route",
        "Chercher « {query} » dans Organic Maps, puis toucher Itinéraire")
    val routeHome = s("route_home", "Open the route home in Organic Maps", "Ouvrir l'itinéraire vers la maison dans Organic Maps")
    val routeWork = s("route_work", "Open the route to work in Organic Maps", "Ouvrir l'itinéraire vers le travail dans Organic Maps")
    val flashlightOn = s("flashlight_on", "Turn the flashlight on", "Allumer la lampe de poche")
    val flashlightOff = s("flashlight_off", "Turn the flashlight off", "Éteindre la lampe de poche")
    val textTo = s("text_to", "Text **{to}**", "Texter **{to}**")
    val textChoose = s("text_choose", "{why} Choose who to text in Cheogram", "{why} Choisir à qui texter dans Cheogram")
    val textPick = s("text_pick", "{why} Pick who to text in Cheogram", "{why} Sélectionner à qui texter dans Cheogram")
    val textNumber = s("text_number", "Text **{to}** in {appName}", "Texter **{to}** dans {appName}")
    val textPerson = s("text_person", "Text **{name}** ({to}) in {appName}", "Texter **{name}** ({to}) dans {appName}")
    val chooseInCheogram = s("choose_in_cheogram", "Choose in Cheogram", "Choisir dans Cheogram")
    val pickInCheogram = s("pick_in_cheogram", "Pick in Cheogram", "Sélectionner dans Cheogram")
    val openInFor = s("open_in_for", "Open in {appName} for {who}", "Ouvrir dans {appName} pour {who}")
    val chooseEmailAppFor = s("choose_email_app_for", "Choose the email app for {who}", "Choisir l'appli de courriel pour {who}")
    val emailTo = s("email_to", "Email **{to}**", "Écrire un courriel à **{to}**")
    val emailPerson = s("email_person", "Email **{name}** ({address})", "Écrire un courriel à **{name}** ({address})")
    val emailToIn = s("email_to_in", "Email **{to}** in {appName}", "Écrire un courriel à **{to}** dans {appName}")
    val emailPersonIn = s("email_person_in", "Email **{name}** ({address}) in {appName}", "Écrire un courriel à **{name}** ({address}) dans {appName}")
    val subject = s("subject", "Subject: {subject}", "Objet : {subject}")
    val lookUp = s("look_up", "Look up **{name}** in your contacts", "Chercher **{name}** dans tes contacts")
    val callTo = s("call_to", "Call **{to}**", "Appeler **{to}**")
    val callPerson = s("call_person", "Call **{name}** ({number})", "Appeler **{name}** ({number})")
    val callPersonLabel = s("call_person_label", "Call **{name}** ({label}, {number})", "Appeler **{name}** ({label}, {number})")
    val openDialer = s("open_dialer", "Open the dialer", "Ouvrir le composeur")
    val saveNote = s("save_note", "Save a note in Robot Notes", "Enregistrer une note dans Notes de Robot")
    val saveNoteTitled = s("save_note_titled", "Save the note **{title}** in Robot Notes", "Enregistrer la note **{title}** dans Notes de Robot")
    val findNotes = s("find_notes", "Search your notes for “{query}”", "Chercher « {query} » dans tes notes")
    // 1.4, Robot Files (F9): the cards' fixed lines (never the words searched for: History keeps a card's line in plain).
    val findFiles = s("find_files", "Search your files", "Chercher dans tes fichiers")
    val readFile = s("read_file", "Read a file to answer", "Lire un fichier pour répondre")
    val foundFiles = plural("found_files", "n", Plural("Found {n} file.", "Found {n} files."),
        Plural("{n} fichier trouvé.", "{n} fichiers trouvés.", "{n} de fichiers trouvés."))
    val noFileMatches = s("no_file_matches", "No file matches.", "Aucun fichier ne correspond.")
    val fileFindFirst = s("file_find_first", "Robot needs to find the file first.", "Robot doit d'abord trouver le fichier.")
    val fileWhich = s("file_which", "Robot couldn't tell which file you mean.", "Robot n'a pas pu savoir de quel fichier tu parles.")
    val fileNoText = s("file_no_text", "Robot has no words from that file to read.", "Robot n'a aucun mot de ce fichier à lire.")
    /** read_file's card once its file was found (History keeps it): the answer follows in the reply. */
    val readFileDone = s("read_file_done", "Robot read the file to answer.", "Robot a lu le fichier pour répondre.")
    val fileNotAnswered = s("file_not_answered", "Robot couldn't answer from the file. Try again in a moment.",
        "Robot n'a pas pu répondre à partir du fichier. Réessaie dans un moment.")
    val addEventAsSaid = s("add_event_as_said", "Add **{title}** ({when})", "Ajouter **{title}** ({when})")
    val addEventTo = s("add_event_to", "Add **{title}** on {when} to *{calendar}*", "Ajouter **{title}** le {when} à *{calendar}*")
    val addEventInApp = s("add_event_in_app", "Add **{title}** on {when} in your calendar app", "Ajouter **{title}** le {when} dans ton appli d'agenda")
    // 1.1, dated reminders: the event with its alert ({alert}: a time, EventText.clock).
    val addEventToAlert = s("add_event_to_alert", "Add **{title}** on {when} to *{calendar}*, with an alert at {alert}",
        "Ajouter **{title}** le {when} à *{calendar}*, avec une alerte à {alert}")
    val addEventInAppAlert = s("add_event_in_app_alert", "Add **{title}** on {when} in your calendar app, with an alert at {alert}",
        "Ajouter **{title}** le {when} dans ton appli d'agenda, avec une alerte à {alert}")
    val addAlertInApp = s("add_alert_in_app", "Your calendar app opens with the event. Robot can't set the alert there: add it before you save.",
        "Ton appli d'agenda s'ouvre avec l'événement. Robot ne peut pas y régler l'alerte : ajoute-la avant d'enregistrer.")
    val chosenCalendarGone = s("chosen_calendar_gone", "The calendar chosen in Settings is gone, so the event goes in {calendar} instead.",
        "L'agenda choisi dans Réglages n'existe plus, alors l'événement va plutôt dans {calendar}.")
    val openCalendarApp = s("open_calendar_app", "Open the calendar app", "Ouvrir l'appli d'agenda")
    val addTo = s("add_to", "Add to {calendar}", "Ajouter à {calendar}")
    // polish-rem-2 R-2.4: a calendar named by an email address, as Robot says it (EventText.calendarName).
    val yourCalendar = s("your_calendar", "your calendar", "ton agenda")
    // 1.0.0: any helper's app ({app}: theNamedApp or theHelpersApp).
    val openHelperApp = s("open_helper_app", "Open {appName}", "Ouvrir {appName}")
    val openHelperAppWith = s("open_helper_app_with", "Open {appName} with: «{text}»", "Ouvrir {appName} avec : « {text} »")
    val theNamedApp = s("the_named_app", "the {name} app", "l'appli {name}")
    val theHelpersApp = s("the_helpers_app", "the helper's app", "l'appli de l'IA externe")
    val openTheApp = s("open_the_app", "Open the app", "Ouvrir l'appli")
    val weatherHere = s("weather_here", "Check the weather here", "Vérifier la météo ici")
    val weatherHereFor = s("weather_here_for", "Check the weather here for {when}", "Vérifier la météo ici pour {when}")
    val weatherHome = s("weather_home", "Check the weather at home", "Vérifier la météo à ton domicile")
    val weatherHomeFor = s("weather_home_for", "Check the weather at home for {when}", "Vérifier la météo à ton domicile pour {when}")
    val weatherIn = s("weather_in", "Check the weather in **{place}**", "Vérifier la météo à **{place}**")
    val weatherInFor = s("weather_in_for", "Check the weather in **{place}** for {when}", "Vérifier la météo à **{place}** pour {when}")
    val rememberPreference = s("remember_preference", "Remember a preference", "Retenir une préférence")
    val rememberThis = s("remember_this", "Remember this", "Retenir ceci")
    val forgetThings = plural("forget_things", "n", Plural(one = "Forget {n} thing from memory", other = "Forget {n} things from memory"),
        Plural(one = "Oublier {n} chose de la mémoire", other = "Oublier {n} choses de la mémoire"))
    val forgetOne = s("forget_one", "Forget from memory", "Oublier de la mémoire")
    val forget = s("forget", "Forget", "Oublier")
    val openUsageAccess = s("open_usage_access", "Open Usage access, so Robot can list the apps you used lately",
        "Ouvrir l'accès aux données d'utilisation, pour que Robot puisse lister les applis que tu as utilisées récemment")
    val unloadModel = s("unload_model", "Unload Robot's model to free about 2 GB of memory (4 GB for an E4B model)",
        "Décharger le modèle de Robot pour libérer environ 2 Go de mémoire (4 Go pour un modèle E4B)")
    val forceStop = s("force_stop", "Open **{appName}**'s App info to force stop it", "Ouvrir Infos sur l'appli de **{appName}** pour forcer son arrêt")
    val unload = s("unload", "Unload", "Décharger")
    val openAppInfo = s("open_app_info", "Open App info", "Ouvrir Infos sur l'appli")
    val openFreeUp = s("open_free_up", "Open Android's Free up space screen", "Ouvrir l'écran Libérer de l'espace d'Android")
    val chooseApp = s("choose_app", "Choose an app to clear its cache", "Choisir une appli pour vider son cache")
    val clearAppCache = s("clear_app_cache", "Open **{appName}**'s App info to clear its cache", "Ouvrir Infos sur l'appli de **{appName}** pour vider son cache")
    val chooseFile = s("choose_file", "Choose a large photo or video to delete", "Choisir une grosse photo ou vidéo à supprimer")
    val clearRobotCache = s("clear_robot_cache", "Clear Robot's cache", "Vider le cache de Robot")
    val clearRobotCacheSize = s("clear_robot_cache_size", "Clear Robot's cache ({size})", "Vider le cache de Robot ({size})")
    val clear = s("clear", "Clear", "Vider")
    val searchWeb = s("search_web", "Search the web for “{query}”", "Chercher « {query} » sur le web")
    val search = s("search", "Search", "Chercher")
    val checkCalendar = s("check_calendar", "Check your calendar for {when}", "Consulter ton agenda pour {when}")
    val browserSearch = s("browser_search", "Search {engine} for “{query}” in your browser", "Chercher « {query} » avec {engine} dans ton navigateur")
    val browserSearchWeb = s("browser_search_web", "Search the web for “{query}” in your browser", "Chercher « {query} » sur le web dans ton navigateur")

    // Invalid calls: what the model is told (its arguments keep their names), and the card shows.
    val unknownTool = s("unknown_tool", "unknown tool", "outil inconnu")
    val notOffered = s("not_offered", "this tool wasn't offered", "cet outil n'a pas été offert")
    val mustBeNumber = s("must_be_number", "{arg} must be a number", "{arg} doit être un nombre")
    val isRequired = s("is_required", "{arg} is required", "{arg} est requis")
    // 1.0.2: no one (or only a template's placeholder) to text, email or call.
    val noRecipient = s("no_recipient", "to is required: ask who it's for", "to est requis : demande pour qui c'est")
    val mustBeText = s("must_be_text", "{arg} must be text", "{arg} doit être du texte")
    val timerNegative = s("timer_negative", "the timer cannot be negative", "la minuterie ne peut pas être négative")
    val timerLength = s("timer_length", "give the timer's length in minutes or seconds", "donne la durée de la minuterie en minutes ou en secondes")
    val timerMax = s("timer_max", "timers can be at most 24 hours", "une minuterie peut durer au plus 24 heures")
    val wholeHourMinute = s("whole_hour_minute", "hour and minute must be whole numbers", "hour et minute doivent être des nombres entiers")
    val hourRange = s("hour_range", "hour must be 0 to 23", "hour doit être de 0 à 23")
    val minuteRange = s("minute_range", "minute must be 0 to 59", "minute doit être de 0 à 59")
    val trueOrFalse = s("true_or_false", "on must be true or false", "on doit être true ou false")
    val emailBody = s("email_body", "give the email a body", "donne un corps au courriel")
    val durationRange = s("duration_range", "duration_minutes must be a whole number from 1 to {max}",
        "duration_minutes doit être un nombre entier de 1 à {max}")
    val titleIsQuestion = s("title_is_question", "the title reads as a question about the calendar, not an event's name: answer it from the calendar instead",
        "le titre se lit comme une question sur l'agenda, pas comme le nom d'un événement : réponds plutôt à partir de l'agenda")
    val dayText = s("day_text", "day must be text like today or Friday", "day doit être du texte comme today ou Friday")
    val engineOneOf = s("engine_one_of", "engine must be one of {engines}", "engine doit être l'un de ceux-ci : {engines}")

    // ToolExecutor's results: the card's line once an action ran (the model reads the English).
    val theSmsApp = s("the_sms_app", "the SMS app", "l'appli SMS")
    val theEmailApp = s("the_email_app", "the email app", "l'appli de courriel")
    val noAppCalled = s("no_app_called", "No app called “{name}” is installed.", "Aucune appli nommée « {name} » n'est installée.")
    // 1.0.0: any helper's app (core ClaudeApp.kt AppHandOff).
    val installApp = s("install_app", "Install {appName}.", "Installe {appName}.")
    val noHelperApp = s("no_helper_app", "No helper opens an app. Set one up in Robot's settings, under Helpers.",
        "Aucune IA externe n'ouvre d'appli. Configures-en une dans les réglages de Robot, sous IA externes.")
    val handOffNote = s("hand_off_note", "Robot opens the {appName} app. Nothing goes to {appName} from Robot.",
        "Robot ouvre l'appli {appName}. Rien ne part vers {appName} depuis Robot.")
    val handOffNoteText = s("hand_off_note_text", "Robot opens the {appName} app with this text and copies it. Nothing is sent until you press Send in {appName}.",
        "Robot ouvre l'appli {appName} avec ce texte et le copie. Rien n'est envoyé tant que tu n'as pas touché Envoyer dans {appName}.")
    val somethingWrong = s("something_wrong", "Something went wrong.", "Quelque chose n'a pas fonctionné.")
    val timerSet = s("timer_set", "Timer set for {duration}.", "Minuterie de {duration} réglée.")
    val noClockTimers = s("no_clock_timers", "No clock app on this phone takes timers.", "Aucune appli d'horloge sur ce téléphone n'accepte les minuteries.")
    val alarmSet = s("alarm_set", "Alarm set for {time}.", "Alarme réglée pour {time}.")
    // 1.1: an alarm only for a time you said (core AlarmWords); a day it won't ring on is offered as a reminder titled so.
    val alarmNoTime = s("alarm_no_time", "Not set: you didn't say a time.", "Pas réglée : tu n'as pas dit d'heure.")
    val alarmOtherTime = s("alarm_other_time", "Not set: {time} isn't a time you said.", "Pas réglée : {time} n'est pas une heure que tu as dite.")
    val reminderTitle = s("reminder_title", "Reminder", "Rappel")
    // 1.1: what Robot says to "cancel my alarm" (RoutineCommand.CantCancel), and its card for the clock app.
    val cantCancelAlarms = s("cant_cancel_alarms", "Robot can't cancel or turn off alarms: do it in your clock app.",
        "Robot ne peut pas annuler ni désactiver les alarmes : fais-le dans ton appli d'horloge.")
    val cantCancelTimers = s("cant_cancel_timers", "Robot can't cancel or stop timers: do it in your clock app.",
        "Robot ne peut pas annuler ni arrêter les minuteries : fais-le dans ton appli d'horloge.")
    // fix-timers-1.2.1: "cancel the timer" (PanelRoutines): Android stops a ringing timer for Robot, never a running one.
    val timerDismissAsked = s("timer_dismiss_asked", "Robot asked your clock app to stop any timer that's ringing.",
        "Robot a demandé à ton appli d'horloge d'arrêter toute minuterie qui sonne.")
    // fix-timers-143-b: "cancel it" for a clock app's timer: said plainly, and one tap opens the clock's timers (never opened unasked).
    val timerClockTap = s("timer_clock_tap", "Robot can't cancel a timer in your clock app: Android doesn't allow it. Tap {open} to see your clock's timers.",
        "Robot ne peut pas annuler une minuterie de ton appli d'horloge : Android ne le permet pas. Touche {open} pour voir les minuteries de ton horloge.")
    val clockTimersTitle = s("clock_timers_title", "Your clock's timers", "Les minuteries de ton horloge")
    val timerRunningOpened = s("timer_running_opened", "Android doesn't let Robot cancel a running timer: your clock's timers are open, cancel it there.",
        "Android ne laisse pas Robot annuler une minuterie en cours : les minuteries de ton horloge sont ouvertes, annule-la là.")
    val timerRunningUnlock = s("timer_running_unlock", "To cancel a running timer, unlock and open your clock app.",
        "Pour annuler une minuterie en cours, déverrouille et ouvre ton appli d'horloge.")
    // fix-1.2.1-b: in car mode or a hands-free voice session Robot opens no clock page; one short spoken line instead.
    val timerHandsFree = s("timer_hands_free", "Robot asked your clock to stop a ringing timer. Cancel a running one in your clock app.",
        "Robot a demandé à ton horloge d'arrêter une minuterie qui sonne. Annule une minuterie en cours dans ton appli d'horloge.")
    val timerRunningClock = s("timer_running_clock", "Android doesn't let Robot cancel a running timer: do it in your clock app.",
        "Android ne laisse pas Robot annuler une minuterie en cours : fais-le dans ton appli d'horloge.")
    // fix-everyday-e: "how much time is left on my timer" (core TimerAsk), from the timers Robot set; the clock's own aren't seen.
    val timerLeft = s("timer_left", "Your timer for {duration} has {left} left. It ends at {time}.",
        "Il reste {left} à ta minuterie de {duration}. Elle finit à {time}.")
    val timerLeftUnless = s("timer_left_unless", "Your timer for {duration} has {left} left, unless you cancelled it in your clock app. It ends at {time}.",
        "Il reste {left} à ta minuterie de {duration}, sauf si tu l'as annulée dans ton appli d'horloge. Elle finit à {time}.")
    // fix-timers-143: "what timers do I have" (core TimerAsk.answer, onlyMine).
    val timerOnlyMine = s("timer_only_mine", "Robot knows only the timers it set, not ones set in your clock app.",
        "Robot ne connaît que les minuteries qu'il a réglées, pas celles réglées dans ton appli d'horloge.")
    val timerNoneSet = s("timer_none_set", "Robot hasn't set a timer. It can't see one set in your clock app: check there.",
        "Robot n'a pas réglé de minuterie. Il ne voit pas celles réglées dans ton appli d'horloge : regarde là.")
    val timerRanOut = s("timer_ran_out", "Your timer for {duration} ran out at {time}. Robot can't see one set in your clock app: check there.",
        "Ta minuterie de {duration} a fini à {time}. Robot ne voit pas celles réglées dans ton appli d'horloge : regarde là.")
    // fix-everyday-c: "cancel my alarm" (PanelRoutines' cancelAlarm, core AlarmCancel): AlarmClock's dismiss, then a check.
    val alarmOffUnlock = s("alarm_off_unlock", "Unlock to turn off an alarm.", "Déverrouille pour désactiver une alarme.")
    val alarmNoneSeen = s("alarm_none_seen", "Robot doesn't see an alarm set.", "Robot ne voit aucune alarme réglée.")
    val alarmOneAtATime = s("alarm_one_at_a_time", "Robot turns off one alarm at a time.", "Robot désactive une alarme à la fois.")
    val alarmTurnOffTitle = s("alarm_turn_off_title", "Turn off your {time} alarm", "Désactiver ton alarme de {time}")
    val turnOff = s("turn_off", "Turn off", "Désactiver")
    val alarmOff = s("alarm_off", "Turned off your {time} alarm.", "J'ai désactivé ton alarme de {time}.")
    val alarmStillOn = s("alarm_still_on", "Your clock app didn't turn off the {time} alarm for Robot.",
        "Ton appli d'horloge n'a pas désactivé l'alarme de {time} pour Robot.")
    val alarmOffAsked = s("alarm_off_asked", "Robot asked your clock app to turn off the {time} alarm, but Android doesn't show Robot whether it did.",
        "Robot a demandé à ton appli d'horloge de désactiver l'alarme de {time}, mais Android ne montre pas à Robot si c'est fait.")
    val alarmsOpened = s("alarms_opened", "Your clock's alarms are open.", "Les alarmes de ton horloge sont ouvertes.")
    // fix-cancel-alarm: "what alarms do I have" (core AlarmCancel.nextLine).
    val alarmNextToday = s("alarm_next_today", "Your next alarm is at {time} today. Android shows Robot only that one: your clock app has the others.",
        "Ta prochaine alarme sonne aujourd'hui à {time}. Android ne montre à Robot que celle-là. Ton appli d'horloge a les autres.")
    val alarmNextTomorrow = s("alarm_next_tomorrow", "Your next alarm is at {time} tomorrow. Android shows Robot only that one: your clock app has the others.",
        "Ta prochaine alarme sonne demain à {time}. Android ne montre à Robot que celle-là. Ton appli d'horloge a les autres.")
    val alarmNextDay = s("alarm_next_day", "Your next alarm is at {time} on {day}. Android shows Robot only that one: your clock app has the others.",
        "Ta prochaine alarme sonne le {day} à {time}. Android ne montre à Robot que celle-là. Ton appli d'horloge a les autres.")
    // fix-alarm-moved: the clock left the alarm on, so Robot says where to finish.
    val alarmFinishThere = s("alarm_finish_there", "Your clock's alarms are open. Turn off the {time} alarm there.",
        "Les alarmes de ton horloge sont ouvertes. Désactive l'alarme de {time} là.")
    val alarmFinishInClock = s("alarm_finish_in_clock", "Turn it off in your clock app's alarms.", "Désactive-la dans les alarmes de ton appli d'horloge.")
    val alarmsInClock = s("alarms_in_clock", "Check in your clock app.", "Vérifie dans ton appli d'horloge.")
    // fix-note-delete: "delete the note about …" (PanelRoutines' deleteNote, core NoteDelete).
    val noteDeleteUnlock = s("note_delete_unlock", "Unlock to delete a note.", "Déverrouille pour supprimer une note.")
    val noteDeleteTitle = s("note_delete_title", "Delete the note “{title}”", "Supprimer la note « {title} »")
    // fix-124-review (review-1.2.4 finding 1): the card's title while it waits and Robot's words aloud, so a misheard
    // note is named before a spoken yes deletes it ("Say yes or no." follows, PanelCardVoice).
    val noteDeleteAsk = s("note_delete_ask", "Delete the note “{title}”?", "Supprimer la note « {title} » ?")
    val noteDeleteWhich = s("note_delete_which", "Which note do you want to delete?", "Quelle note veux-tu supprimer ?")
    val noteDeleteNone = s("note_delete_none", "Robot didn't find a note about {what}.", "Robot n'a pas trouvé de note sur {what}.")
    val noteDeleteNoNotes = s("note_delete_no_notes", "You have no notes.", "Tu n'as aucune note.")
    val noteDeleted = s("note_deleted", "Deleted the note “{title}”.", "J'ai supprimé la note « {title} ».")
    val noteDeleteFailed = s("note_delete_failed", "Robot couldn't delete that note.", "Robot n'a pas pu supprimer cette note.")
    val noteRestored = s("note_restored", "The note is back in your notes.", "La note est de retour dans tes notes.")
    val noteNotRestored = s("note_not_restored", "Robot couldn't put the note back.", "Robot n'a pas pu remettre la note.")
    val openClockApp = s("open_clock_app", "Open your clock app", "Ouvrir ton appli d'horloge")
    val tapOpenClock = s("tap_open_clock", "Tap {open} to open your clock app.", "Touche {open} pour ouvrir ton appli d'horloge.")
    val noClockAlarms = s("no_clock_alarms", "No clock app on this phone takes alarms.", "Aucune appli d'horloge sur ce téléphone n'accepte les alarmes.")
    val opened = s("opened", "Opened {appName}.", "J'ai ouvert {appName}.")
    val didntOpen = s("didnt_open", "{appName} didn't open.", "Impossible d'ouvrir {appName}.")
    val mapsOpened = s("maps_opened", "Opened Organic Maps search.", "J'ai ouvert la recherche d'Organic Maps.")
    val mapsOpenedRoute = s("maps_opened_route", "Opened an Organic Maps search for it: pick the place, then tap Route for directions.",
        "J'ai ouvert une recherche d'Organic Maps : choisis l'endroit, puis touche Itinéraire pour avoir l'itinéraire.")
    val noOrganicMaps = s("no_organic_maps", "Organic Maps isn't installed.", "Organic Maps n'est pas installé.")
    val sentNear = s("sent_near", "Sent to {server}: “{what}” near {lat}, {lon}", "Envoyé à {server} : « {what} » près de {lat}, {lon}")
    val nearestOpened = s("nearest_opened", "Opened in your maps app the nearest one OpenStreetMap knows, {far} away in a straight line.",
        "J'ai ouvert dans ton appli de cartes le lieu le plus proche que connaît OpenStreetMap, à {far} à vol d'oiseau.")
    val placeFar = s("place_far", "{place} · {far}", "{place} · {far}")
    val noFlashlight = s("no_flashlight", "This phone has no flashlight.", "Ce téléphone n'a pas de lampe de poche.")
    val flashlightIsOn = s("flashlight_is_on", "Flashlight on.", "Lampe de poche allumée.")
    val flashlightIsOff = s("flashlight_is_off", "Flashlight off.", "Lampe de poche éteinte.")
    val allowContacts = s("allow_contacts", "Allow Robot to read your contacts in the Robot app.", "Autorise Robot à lire tes contacts dans l'appli Robot.")
    val textsOff = s("texts_off", "Texts are turned off in Robot's settings.", "Les textos sont désactivés dans les réglages de Robot.")
    val installCheogramOrSms = s("install_cheogram_or_sms", "Install Cheogram, or choose the SMS app in Robot's settings.",
        "Installe Cheogram, ou choisis l'appli SMS dans les réglages de Robot.")
    val noSmsApp = s("no_sms_app", "No SMS app is installed.", "Aucune appli SMS n'est installée.")
    val smsNoXmpp = s("sms_no_xmpp", "The SMS app can't text an XMPP address.", "L'appli SMS ne peut pas texter une adresse XMPP.")
    val badXmpp = s("bad_xmpp", "That XMPP address can't be used.", "Cette adresse XMPP ne peut pas être utilisée.")
    val badNumber = s("bad_number", "That phone number couldn't be read.", "Ce numéro de téléphone n'a pas pu être lu.")
    val noOneInPeople = s("no_one_in_people", "No one in {people} matches “{name}”, and Robot can't read your contacts.",
        "Personne dans {people} ne correspond à « {name} », et Robot ne peut pas lire tes contacts.")
    /** seal-people: no contact matches while People can't be opened (the phone locked). */
    val noContactPeopleLocked = s("no_contact_people_locked", "No contact matches “{name}”, and {people} opens once you unlock.",
        "Aucun contact ne correspond à « {name} », et Robot ouvre {people} une fois le téléphone déverrouillé.")
    val noNumber = s("no_number", "No matching contact has a phone number.", "Aucun contact correspondant n'a de numéro de téléphone.")
    val noNumberOrXmpp = s("no_number_or_xmpp", "No matching contact has a phone number or XMPP address.",
        "Aucun contact correspondant n'a de numéro de téléphone ni d'adresse XMPP.")
    val noEmailApp = s("no_email_app", "No email app is installed.", "Aucune appli de courriel n'est installée.")
    val noEmailAddress = s("no_email_address", "No matching contact has an email address.", "Aucun contact correspondant n'a d'adresse courriel.")
    val noOneToText = s("no_one_to_text", "Robot didn't find who to text.", "Robot n'a pas trouvé à qui texter.")
    val draftOpened = s("draft_opened", "Opened a draft in {appName}: nothing is sent until Send is pressed there.",
        "J'ai ouvert un brouillon dans {appName} : rien n'est envoyé tant que tu n'as pas touché Envoyer là-bas.")
    val installCheogram = s("install_cheogram", "Install Cheogram.", "Installe Cheogram.")
    val cheogramDraftKept = s("cheogram_draft_kept",
        "Opened a draft in Cheogram: nothing is sent until Send is pressed there. If that chat already had a draft, the old one stays.",
        "J'ai ouvert un brouillon dans Cheogram : rien n'est envoyé tant que tu n'as pas touché Envoyer là-bas. Si cette conversation avait déjà un brouillon, l'ancien reste.")
    val cheogramDraftAdded = s("cheogram_draft_added",
        "Opened a draft in Cheogram: nothing is sent until Send is pressed there. With several accounts, choose the account first. If that chat already had a draft, the text is added after it.",
        "J'ai ouvert un brouillon dans Cheogram : rien n'est envoyé tant que tu n'as pas touché Envoyer là-bas. Avec plusieurs comptes, choisis d'abord le compte. Si cette conversation avait déjà un brouillon, le texte est ajouté après.")
    val cheogramList = s("cheogram_list",
        "Opened Cheogram's contact list: pick who it goes to, and their chat opens with the message. Nothing is sent until Send is pressed there.",
        "J'ai ouvert la liste de contacts de Cheogram : choisis à qui ça va, et sa conversation s'ouvre avec le message. Rien n'est envoyé tant que tu n'as pas touché Envoyer là-bas.")
    val cheogramShare = s("cheogram_share",
        "Opened Cheogram with the message: choose who it goes to there. Nothing is sent until Send is pressed.",
        "J'ai ouvert Cheogram avec le message : choisis à qui ça va là-bas. Rien n'est envoyé tant que tu n'as pas touché Envoyer.")
    val noOneToEmail = s("no_one_to_email", "Robot didn't find who to email.", "Robot n'a pas trouvé à qui écrire.")
    val foundContacts = plural("found_contacts", "n", Plural(one = "Found {n} contact.", other = "Found {n} contacts."),
        Plural(one = "{n} contact trouvé.", other = "{n} contacts trouvés."))
    val noteNotSaved = s("note_not_saved", "The note couldn't be saved.", "La note n'a pas pu être enregistrée.")
    val savedToNotes = s("saved_to_notes", "Saved to Robot Notes.", "Enregistré dans Notes de Robot.")
    // fix-note-answer: "write down how to say …" with no answer from the model (core NoteDictation.Answered).
    val noteNoAnswer = s("note_no_answer", "I didn't find an answer, so I kept your note as you said it.", "Je n'ai pas trouvé de réponse, alors j'ai gardé ta note telle que tu l'as dite.")
    /** seal-notes: over the lock screen the notes are sealed under a key that needs the phone unlocked. */
    val notesLocked = s("notes_locked", "Your notes open once you unlock the phone.", "Tes notes s'ouvrent une fois le téléphone déverrouillé.")
    /** fix-seal-lows-d 1: every note is a newer Robot's, so unlocking won't open them. */
    val notesTooNew = s("notes_too_new", "Your notes were saved by a newer Robot, and this one can't read them. Update Robot, or delete them with Delete these in Notes.",
        "Tes notes ont été enregistrées par un Robot plus récent et ne peuvent pas être lues ici. Mets Robot à jour, ou supprime-les avec Supprimer celles-ci dans Notes.")
    val noNoteMatches = s("no_note_matches", "No note matches “{query}”.", "Aucune note ne correspond à « {query} ».")
    val foundNotes = plural("found_notes", "n", Plural(one = "Found {n} note.", other = "Found {n} notes."),
        Plural(one = "{n} note trouvée.", other = "{n} notes trouvées."))
    val found = s("found", "Found: {titles}.", "Trouvé : {titles}.")
    val allowCalendarWrite = s("allow_calendar_write", "Allow Robot to use your calendar in the Robot app.", "Autorise Robot à utiliser ton agenda dans l'appli Robot.")
    val noCalendarApp = s("no_calendar_app", "No calendar app is installed.", "Aucune appli d'agenda n'est installée.")
    val couldntReadDate = s("couldnt_read_date", "Robot couldn't read the date.", "Robot n'a pas pu lire la date.")
    val addedToCalendar = s("added_to_calendar", "Added to the calendar.", "Ajouté à l'agenda.")
    // 1.1: Robot's own line after an event it added, from its card (what Robot says, never the model's words).
    val eventAdded = s("event_added", "Added to {calendar}: “{title}”, {when}.", "Ajouté à {calendar} : « {title} », {when}.")
    val eventAddedAlert = s("event_added_alert", "Added to {calendar}: “{title}”, {when}, with an alert at {alert}.",
        "Ajouté à {calendar} : « {title} », {when}, avec une alerte à {alert}.")
    val eventAddedNoAlert = s("event_added_no_alert", "Added to {calendar}: “{title}”, {when}. Its alert couldn't be set: add one in your calendar app.",
        "Ajouté à {calendar} : « {title} », {when}. Son alerte n'a pas pu être réglée : ajoute-la dans ton appli d'agenda.")
    // polish-rem-2-b R-2.3: a reminder asked for at a time you didn't say: Robot's line says none is set, and how to get one.
    val remindNoAlert = s("remind_no_alert", "No alert is set: ask again with the time it should ring.",
        "Aucune alerte n'est réglée : redemande avec l'heure où elle doit sonner.")
    // polish-rem-2 R-2.1, R-2.2: an alert asked for whose time has passed: the card and Robot's line say so.
    val alertPassedOffer = s("alert_passed_offer", "Its {passed} alert has passed: the alert is at {alert} instead.",
        "Son alerte de {passed} est passée : l'alerte est plutôt à {alert}.")
    val alertPassedNone = s("alert_passed_none", "Its {passed} alert has passed, so none is set: say a time to get one.",
        "Son alerte de {passed} est passée, alors aucune n'est réglée : dis une heure pour en avoir une.")
    // polish-rem-alerts: no app shows calendar alerts and Robot's notifications are off, so the alert can't reach you.
    val alertUnseen = s("alert_unseen", "Its alert can't reach you: no app here shows calendar alerts and Robot's notifications are off. Allow them in Android's settings.",
        "Son alerte ne peut pas te joindre : aucune appli ici n'affiche les alertes d'agenda et les notifications de Robot sont désactivées. Autorise-les dans les paramètres d'Android.")
    // polish-rem-alerts: Robot's own reminder notice (app sys/OwnAlerts.kt), its text ({time}: EventText.clock) and its channel.
    val ownAlertTitle = s("own_alert_title", "Reminder", "Rappel")
    val ownAlertText = s("own_alert_text", "{title} at {time}", "{title} à {time}")
    val ownAlertChannel = s("own_alert_channel", "Reminders Robot added", "Rappels ajoutés par Robot")
    val eventAddedAlertPassed = s("event_added_alert_passed", "Added to {calendar}: “{title}”, {when}. Its alert time had passed, so none is set.",
        "Ajouté à {calendar} : « {title} », {when}. L'heure de son alerte était passée, alors aucune n'est réglée.")
    val repeatFirstAlert = s("repeat_first_alert", "The first alert is on {day}.", "La première alerte est le {day}.")
    val calendarAppOpenedAlert = s("calendar_app_opened_alert", "Opened the calendar app with the event: add the alert there, then save it.",
        "J'ai ouvert l'appli d'agenda avec l'événement : ajoute l'alerte là-bas, puis enregistre-le.")
    val calendarAppOpened = s("calendar_app_opened", "Opened the calendar app with the event: it is added only when saved there.",
        "J'ai ouvert l'appli d'agenda avec l'événement : il est ajouté seulement quand tu l'enregistres là-bas.")
    val allowCalendarRead = s("allow_calendar_read", "Allow Robot to read your calendar in the Robot app.", "Autorise Robot à lire ton agenda dans l'appli Robot.")
    val couldntReadDay = s("couldnt_read_day", "Robot couldn't read the day.", "Robot n'a pas pu lire le jour.")
    val weatherNeedsLocation = s("weather_needs_location",
        "To check the weather where you are, allow location for Robot in the Robot app, or set a Home for weather in Robot's settings. You can also name a town.",
        "Pour vérifier la météo là où tu es, autorise la localisation pour Robot dans l'appli Robot, ou choisis un domicile pour la météo dans les réglages de Robot. Tu peux aussi nommer une ville.")
    val weatherPlaceNotSent = s("weather_place_not_sent", "That place looked like it contained personal details, so Robot didn't send it to Open-Meteo. Name a town instead.",
        "Ce lieu semblait contenir des renseignements personnels, alors Robot ne l'a pas envoyé à Open-Meteo. Nomme plutôt une ville.")
    val forecastHere = s("forecast_here", "Forecast for where you are, from Open-Meteo.", "Prévisions pour là où tu es, d'Open-Meteo.")
    val forecastHome = s("forecast_home", "Forecast for your Home for weather, from Open-Meteo.", "Prévisions pour ton domicile, d'Open-Meteo.")
    val forecastHomeNoFix = s("forecast_home_no_fix", "Robot couldn't tell where you are: forecast for your Home for weather, from Open-Meteo.",
        "Robot n'a pas pu savoir où tu es : prévisions pour ton domicile, d'Open-Meteo.")
    val forecastNamed = s("forecast_named", "Forecast from Open-Meteo.", "Prévisions d'Open-Meteo.")
    val whereYouAre = s("where_you_are", "Where you are", "Là où tu es")
    val sentToOpenMeteoNamed = s("sent_to_open_meteo_named", "Sent to Open-Meteo: “{place}” (to find it), then {coords}",
        "Envoyé à Open-Meteo : « {place} » (pour le trouver), puis {coords}")
    val sentToOpenMeteo = s("sent_to_open_meteo", "Sent to Open-Meteo: {coords}", "Envoyé à Open-Meteo : {coords}")
    val weatherSpoken = s("weather_spoken", "{place}. {days}", "{place}. {days}")
    val couldntReadPhone = s("couldnt_read_phone", "Robot couldn't read that on this phone.", "Robot n'a pas pu lire ça sur ce téléphone.")
    val readOnPhone = s("read_on_phone", "Read on this phone; nothing left it.", "Lu sur ce téléphone; rien n'en est sorti.")
    val cantStopItself = s("cant_stop_itself", "Robot can't stop itself. Say “free up memory” to unload its model.",
        "Robot ne peut pas s'arrêter lui-même. Dis « libère de la mémoire » pour décharger son modèle.")
    val usageAccessOpened = s("usage_access_opened", "Opened Usage access: turn it on for Robot, then ask again to see the apps you used lately.",
        "J'ai ouvert l'accès aux données d'utilisation : active-le pour Robot, puis redemande pour voir les applis que tu as utilisées récemment.")
    val usageAccessDidntOpen = s("usage_access_didnt_open", "Android's Usage access page didn't open.",
        "La page d'accès aux données d'utilisation d'Android ne s'est pas ouverte.")
    val appInfoForceStop = s("app_info_force_stop", "Opened {appName}'s App info: tap Force stop there. It may start again later.",
        "J'ai ouvert Infos sur l'appli de {appName} : touche Forcer l'arrêt là-bas. L'appli pourrait redémarrer plus tard.")
    val appInfoDidntOpen = s("app_info_didnt_open", "{appName}'s App info didn't open.", "Impossible d'ouvrir Infos sur l'appli de {appName}.")
    val turnOnUsageAccessForApps = s("turn_on_usage_access_for_apps",
        "Turn on Usage access for Robot ({page} in the Robot app) so it can list the apps using the most space.",
        "Active l'accès aux données d'utilisation pour Robot ({page} dans l'appli Robot) pour qu'il puisse lister les applis qui prennent le plus d'espace.")
    val couldntReadAppSizes = s("couldnt_read_app_sizes", "Robot couldn't read the apps' sizes.", "Robot n'a pas pu lire la taille des applis.")
    val allowMedia = s("allow_media", "Allow photos and videos for Robot in the Robot app, so it can find the largest ones.",
        "Autorise les photos et vidéos pour Robot dans l'appli Robot, pour qu'il puisse trouver les plus grosses.")
    val mediaPartial = s("media_partial", "Robot sees only the photos and videos you picked, and none of them is there.",
        "Robot voit seulement les photos et vidéos que tu as choisies, et aucune ne fait l'affaire.")
    val noMedia = s("no_media", "No photos or videos found.", "Aucune photo ni vidéo trouvée.")
    val freeUpOpened = s("free_up_opened", "Opened Android's Free up space screen.", "J'ai ouvert l'écran Libérer de l'espace d'Android.")
    val freeUpDidntOpen = s("free_up_didnt_open", "Android's Free up space screen didn't open.", "L'écran Libérer de l'espace d'Android ne s'est pas ouvert.")
    val cacheCleared = s("cache_cleared", "Cleared {size} of Robot's cache.", "J'ai vidé {size} du cache de Robot.")
    val appInfoClearCache = s("app_info_clear_cache", "Opened {appName}'s App info: tap Storage and cache, then Clear cache.",
        "J'ai ouvert Infos sur l'appli de {appName} : touche Stockage et cache, puis Vider le cache.")
    val appPageDidntOpen = s("app_page_didnt_open", "The app's info page didn't open.", "La page d'infos de l'appli ne s'est pas ouverte.")
    val deleteDidntOpen = s("delete_didnt_open", "Android's delete confirmation didn't open.", "La confirmation de suppression d'Android ne s'est pas ouverte.")
    val appPaste = s("app_paste", "Opened {appName}. Paste your question in {appName}: it's on the clipboard.",
        "J'ai ouvert {appName}. Colle ta question dans {appName} : elle est dans le presse-papiers.")
    val appWithQuestion = s("app_with_question", "Opened {appName} with your question: press Send there if it isn't sent. It's on the clipboard too.",
        "J'ai ouvert {appName} avec ta question : touche Envoyer là-bas si elle n'est pas envoyée. Elle est aussi dans le presse-papiers.")

    // CallPlacer: a call's card.
    val noOneToCall = s("no_one_to_call", "Robot didn't find who to call.", "Robot n'a pas trouvé qui appeler.")
    val noPhoneApp = s("no_phone_app", "No phone app opened.", "Aucune appli de téléphone ne s'est ouverte.")
    val dialerWithNumber = s("dialer_with_number", "The dialer is open with the number: tap Call.", "Le composeur est ouvert avec le numéro : touche Appeler.")
    val dialerCovered = s("dialer_covered", "The phone lock covers the dialer: tap Emergency call on its screen.", "Le blocage couvre le composeur : touche Appel d’urgence sur son écran.")
    val callLockPermission = s("call_lock_permission", "Robot didn't call. During a phone lock it needs the Phone permission to place a call. Allow it on the lock's People row when the lock ends.",
        "Robot n'a pas appelé. Pendant un blocage, il lui faut l'autorisation Téléphone pour passer un appel. Accorde-la à la ligne Personnes du blocage, une fois le blocage terminé.")
    val callLockJustDoIt = s("call_lock_just_do_it", "Robot didn't call. During a phone lock a call goes through its card, and calls are set to Just do it. Set them to Ask first in Settings › Actions when the lock ends.",
        "Robot n'a pas appelé. Pendant un blocage, un appel passe par sa carte, et les appels sont réglés à Faire sans demander. Règle-les à Demander d'abord dans Réglages › Actions, une fois le blocage terminé.")
    val callLockCovered = s("call_lock_covered", "Robot didn't call. The phone lock covers the dialer. Ask again and tap Call on the card.",
        "Robot n'a pas appelé. Le blocage couvre le composeur. Redemande-le et touche Appeler sur la carte.")
    val callLockNotAllowed = s("call_lock_not_allowed", "Robot didn't call. This phone lock doesn't allow calls to that number. Only emergency calls and the People the lock names can go through until it ends.",
        "Robot n'a pas appelé. Ce blocage ne permet pas d'appeler ce numéro. Seuls les appels d'urgence et les Personnes nommées par le blocage passent jusqu'à sa fin.")
    val calling = s("calling", "Calling.", "Appel en cours.")
    val dialerOpen = s("dialer_open", "The dialer is open: tap Call.", "Le composeur est ouvert : touche Appeler.")

    // WebTool and BrowserSearchTool: a web search's card, and a search in your browser.
    val sentTo = s("sent_to", "Sent to {who}: “{query}”", "Envoyé à {who} : « {query} »")
    val noWebAnswer = s("no_web_answer", "Robot's model couldn't answer from the web results. Please try again.",
        "Le modèle de Robot n'a pas pu répondre à partir des résultats web. Réessaie.")
    val browserOpened = s("browser_opened", "Opened {engine} in your browser.", "J'ai ouvert {engine} dans ton navigateur.")
    val noBrowser = s("no_browser", "No browser opened the search.", "Aucun navigateur n'a ouvert la recherche.")

    // 1.4.2 (fix-calendar-repeat): a repeating event's card and line, and the repeat Robot can't write.
    val addRepeatTo = s("add_repeat_to", "Add **{title}** to *{calendar}*: {when}", "Ajouter **{title}** à *{calendar}* : {when}")
    /** fix-calendar-start-143: the calendar app's editor may not take the repeat (one showed "No repetition"): the card says to set it there. */
    val addRepeatInAppSet = s("add_repeat_in_app_set", "Add **{title}** on {first} in your calendar app, then set it to repeat there ({repeat})",
        "Ajouter **{title}** le {first} dans ton appli d'agenda, puis y régler la répétition ({repeat})")
    val calendarAppOpenedRepeat = s("calendar_app_opened_repeat", "Opened the calendar app with the first one: set it to repeat there ({repeat}), then save it.",
        "J'ai ouvert l'appli d'agenda avec le premier : règles-y la répétition ({repeat}), puis enregistre-le.")
    /** fix-calendar-start-143: a start date the repeat doesn't fall on ("every Friday starting the 14th"): the card says so. */
    val repeatStartOff = s("repeat_start_off", "{day} isn't one of its days, so it starts on {first}.", "Le {day} n'est pas un de ses jours, alors il commence le {first}.")
    /** fix-calendar-143-rc2 (CAL-1): a daily or weekly series said with no time: the model asks for it. */
    val repeatAskTime = s("repeat_ask_time", "No time was said for the repeat: ask what time it starts, or whether it's all day.",
        "Aucune heure n'a été dite pour la répétition : demande à quelle heure elle commence, ou si c'est toute la journée.")
    /** fix-calendar-143-rc2-b (cal-143-11, cal-143-19): a start on a day this month doesn't have ("starting the 31st" in November): the model asks. */
    // fix-calendar-143-rc2-c (the main session's call 5): a series whose first date has passed names the next one to come.
    val repeatNext = s("repeat_next", "{first} has passed; the next is {next}.", "Le {first} est passé ; le prochain est le {next}.")
    val repeatNoSuchDay = s("repeat_no_such_day", "This month has no day {day}: ask which day the repeat starts.",
        "Ce mois-ci n'a pas de jour {day} : demande quel jour commence la répétition.")
    val addRepeatInApp = s("add_repeat_in_app", "Add **{title}** in your calendar app: {when}", "Ajouter **{title}** dans ton appli d'agenda : {when}")
    val eventAddedRepeat = s("event_added_repeat", "Added to {calendar}: “{title}”. {when}.", "Ajouté à {calendar} : « {title} ». {when}.")
    // polish-rem-4 (R-4.1): a series whose alert went in says so, as a one-off's line does.
    val eventAddedRepeatAlert = s("event_added_repeat_alert",
        "Added to {calendar}: “{title}”. {when}, with an alert at {alert}.", "Ajouté à {calendar} : « {title} ». {when}, avec une alerte à {alert}.")
    val eventAddedRepeatNoAlert = s("event_added_repeat_no_alert", "Added to {calendar}: “{title}”. {when}. Its alert couldn't be set: add one in your calendar app.", "Ajouté à {calendar} : « {title} ». {when}. Son alerte n'a pas pu être réglée : ajoute-la dans ton appli d'agenda.")
    val repeatFrom = s("repeat_from", "{repeat}, from {first}", "{repeat}, à partir du {first}")
    // polish-rem-4 (R-4.2): a series with an end names its last day; one that would end before its first day says so.
    val repeatUntil = s("repeat_until", "{repeat}, until {last}", "{repeat}, jusqu'au {last}")
    val repeatEndsFirst = s("repeat_ends_first", "It would end on {end}, before its first day, {first}. Say an end after its first day.",
        "La série finirait le {end}, avant son premier jour, le {first}. Dis une fin après son premier jour.")
    val repeatDaily = s("repeat_daily", "Every day", "Tous les jours")
    val repeatWeekdays = s("repeat_weekdays", "Every weekday", "En semaine")
    val repeatWeekly = s("repeat_weekly", "Every {days}", "Chaque {days}")
    val repeatWeeks = s("repeat_weeks", "Every {n} weeks on {days}", "Toutes les {n} semaines le {days}")
    val repeatMonthNth = s("repeat_month_nth", "The {nth} {day} of every month", "Le {nth} {day} de chaque mois")
    val repeatMonthDay = s("repeat_month_day", "Every month on day {day}", "Le {day} de chaque mois")
    val repeatYearly = s("repeat_yearly", "Every year on {month} {day}", "Chaque année le {day} {month}")
    val repeatAnd = s("repeat_and", "{a} and {b}", "{a} et {b}")
    val repeatUnsupported = s("repeat_unsupported", "I can't add that repeat, so nothing was added. I can do every day, weekdays, every Friday, every other Friday, every 3 weeks, the 15th of every month, the first Monday of every month, or every year on a date.",
        "Je ne peux pas ajouter cette répétition, alors rien n'a été ajouté. Je sais faire tous les jours, en semaine, chaque vendredi, un vendredi sur deux, toutes les 3 semaines, le 15 de chaque mois, le premier lundi du mois ou chaque année à une date.")
    val dayMonday = s("day_monday", "Monday", "lundi")
    val dayTuesday = s("day_tuesday", "Tuesday", "mardi")
    val dayWednesday = s("day_wednesday", "Wednesday", "mercredi")
    val dayThursday = s("day_thursday", "Thursday", "jeudi")
    val dayFriday = s("day_friday", "Friday", "vendredi")
    val daySaturday = s("day_saturday", "Saturday", "samedi")
    val daySunday = s("day_sunday", "Sunday", "dimanche")
    val nthFirst = s("nth_first", "first", "premier")
    val nthSecond = s("nth_second", "second", "deuxième")
    val nthThird = s("nth_third", "third", "troisième")
    val nthFourth = s("nth_fourth", "fourth", "quatrième")
    val nthLast = s("nth_last", "last", "dernier")
}
