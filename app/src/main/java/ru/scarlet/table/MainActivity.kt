package ru.scarlet.table

import android.os.Bundle
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal val Ink = Color(0xFF0D0F14)
internal val Navy = Color(0xFF13161D)
internal val Panel = Color(0xFF1B202A)
internal val Gold = Color(0xFFD4AF37)
internal val ActiveGold = Color(0xFFE8C76A)
internal val Bronze = Color(0xFFB8860B)
internal val Paper = Color(0xFFF8FAFC)
internal val Muted = Color(0xFF94A3B8)
internal val Line = Color(0xFF2A303C)
internal val Green = Color(0xFF22C55E)
internal val Scarlet = Color(0xFFEF4444)

// Float corner sizes are physical pixels. Hairline borders stay one pixel at every density.
internal val Tile = RoundedCornerShape(12f)
internal val Edge = androidx.compose.foundation.BorderStroke(androidx.compose.ui.unit.Dp.Hairline, Line)
private val ContentWidth = 680.dp
private val SystemInsets @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            MaterialTheme(
                shapes = Shapes(Tile, Tile, Tile, Tile, Tile),
                colorScheme = darkColorScheme(
                    primary = Gold, onPrimary = Ink, primaryContainer = ActiveGold, onPrimaryContainer = Ink,
                    secondary = ActiveGold, onSecondary = Ink, secondaryContainer = ActiveGold, onSecondaryContainer = Ink,
                    tertiary = Bronze, onTertiary = Ink, background = Ink, onBackground = Paper,
                    surface = Panel, onSurface = Paper, surfaceVariant = Navy, onSurfaceVariant = Muted,
                    surfaceContainer = Panel, surfaceContainerLow = Navy, surfaceContainerHigh = Panel,
                    surfaceContainerHighest = Line, surfaceContainerLowest = Ink, surfaceTint = Color.Transparent,
                    inverseSurface = Panel, inverseOnSurface = Paper, inversePrimary = ActiveGold,
                    outline = Line, outlineVariant = Line, error = Scarlet, onError = Ink
                )
            ) { ScarletTable(viewModel()) }
        }
    }
}

@Composable
private fun ScarletTable(model: TableModel) {
    CompositionLocalProvider(LocalContentColor provides Paper, LocalLiteMode provides model.liteMode, LocalFps provides model.options.fps,
        LocalCardStyle provides model.profile.career.cards, LocalChipStyle provides model.profile.career.chips) { TablePages(model) }
}

@Composable
private fun TablePages(model: TableModel) {
    val audio = rememberAudio(model.options.effects, model.options.music, model.options.haptics)
    var fromCareer by rememberSaveable { mutableStateOf(false) }
    var fromMissions by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    SessionClock(model, settings || model.profile.wallet.round(Game.CRASH) != null ||
        model.profile.rise.wallet.round(Game.CRASH) != null || model.practice.round(Game.CRASH) != null ||
        model.match?.wallet?.round(Game.CRASH) != null || model.match?.extras?.shared?.status == "running")
    if (settings) AlertDialog(
        shape = Tile,
        onDismissRequest = { settings = false },
        title = { Text("Настройки") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Лёгкий режим", Modifier.weight(1f))
                    Switch(model.liteMode, model::changeLiteMode, Modifier.semantics { contentDescription = "Лёгкий режим графики" })
                }
                Text("Уменьшает размер текстур и отключает часть анимаций. Полезно, если игра подтормаживает.", color = Muted)
                SettingsControls(model)
            }
        }, confirmButton = { TextButton(onClick = { settings = false }) { Text("Готово") } })

    var route by rememberSaveable { mutableStateOf("home") }
    var confirm by remember { mutableStateOf(false) }
    val activeRoute = route
    val practiceGame = activeRoute.startsWith("d:")
    val riseGame = activeRoute.startsWith("r:")
    val tournamentGame = activeRoute.startsWith("t:")
    val tournamentCredit = activeRoute == "lan-credit"
    val tournamentScreen = tournamentGame || tournamentCredit
    val game = if (practiceGame || tournamentGame || riseGame || activeRoute.startsWith("p:")) Game.valueOf(activeRoute.substringAfter(':')) else null
    val match = model.match
    val focus = LocalFocusManager.current
    val pages = rememberSaveableStateHolder()
    val wallet = when { practiceGame -> model.practice; tournamentScreen -> match?.wallet; riseGame -> model.profile.rise.wallet; else -> model.profile.wallet }
    val placingBet = game != null && wallet != null && wallet.round(game) == null
    val snack = remember { SnackbarHostState() }

    fun navigate(dest: String) {
        focus.clearFocus()
        snack.currentSnackbarData?.dismiss()
        model.clearError()
        audio.tap()
        fromCareer = activeRoute == "career" && dest.startsWith("p:")
        fromMissions = activeRoute == "missions" && dest.startsWith("p:")
        route = dest
    }
    fun back() { navigate(when { practiceGame -> "practice"; fromMissions -> "missions"; fromCareer -> "career"; activeRoute in listOf("history","replay") -> "statistics"; tournamentScreen -> "lan"; riseGame -> "rise"; else -> "home" }) }

    BackHandler(activeRoute != "home") { back() }
    LaunchedEffect(model.error, settings) {
        if (!settings) model.error?.let { snack.showSnackbar(it); model.clearError() }
    }
    if (settings) model.error?.let { message ->
        AlertDialog(onDismissRequest = model::clearError, text = { Text(message) },
            confirmButton = { TextButton(model::clearError) { Text("Закрыть") } })
    }
    LaunchedEffect(tournamentScreen, match?.phase) {
        if (tournamentScreen && match?.phase != "active") {
            focus.clearFocus()
            route = "lan"
        }
    }
    LaunchedEffect(model.practice.round(Game.CRASH)?.started) {
        while (model.practice.round(Game.CRASH) != null) {
            delay(180)
            model.updatePractice()
        }
    }
    LaunchedEffect(model.profile.wallet.round(Game.CRASH)?.started) {
        while (model.profile.wallet.round(Game.CRASH) != null) {
            delay(180)
            model.refreshPersonal()
        }
    }
    LaunchedEffect(model.profile.rise.wallet.round(Game.CRASH)?.started, model.profile.rise.status) {
        while (model.profile.rise.status == "active" && model.profile.rise.wallet.round(Game.CRASH) != null) {
            delay(180)
            model.refreshRise()
        }
    }
    LaunchedEffect(riseGame, model.profile.rise.status, model.loadingProfile) {
        if (!model.loadingProfile && riseGame && model.profile.rise.status != "active") route = "rise"
    }
    if (confirm) AlertDialog(
        shape = Tile,
        onDismissRequest = { confirm = false },
        title = { Text(if (model.hosting && match?.phase == "active") "Отменить матч?" else "Выйти из комнаты?") },
        text = { Text(if (model.hosting && match?.phase == "active") "Матч завершится для всех участников."
            else if (match?.phase == "active") "Вы можете подключиться снова по IP ведущего." else "Вы вернётесь к поиску комнат.") },
        confirmButton = { TextButton(onClick = { confirm = false; model.leave() }) { Text("Выйти") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Вернуться") } }
    )
    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(SystemInsets.only(WindowInsetsSides.Horizontal))) {
            TableHeader(
                title = if (practiceGame) "Тренировка · ${game?.title}" else game?.title ?: when (activeRoute) {
                    "home" -> stringResource(R.string.app_name)
                    "practice" -> "Тренировка"
                    "career" -> "Карьера"
                    "replay" -> "Лучшие моменты"
                    "history" -> "Журнал раундов"
                    "rise" -> "Подъём с нуля"
                    "statistics" -> "Личная статистика"
                    "achievements" -> "Достижения"
                    "missions" -> "Испытания"
                    "credit" -> "Кредиты"
                    "lan-credit" -> "Кредиты матча"
                    "top" -> "Пополнение"
                    else -> "LAN-турнир"
                },
                home = activeRoute == "home",
                onBack = ::back,
                action = {
                    if (activeRoute == "home") IconButton(onClick = { settings = true }) {
                        Text("⚙", Modifier.semantics { contentDescription = "Настройки графики" }, color = Muted, fontSize = 24.sp)
                    } else if (activeRoute.startsWith("p:") && game != null) {
                        val favorite = game.name in model.favorites
                        IconButton(onClick = { model.toggleFavorite(game) }) {
                            Text(if (favorite) "★" else "☆", Modifier.semantics {
                                contentDescription = if (favorite) "Убрать из избранного" else "Добавить в избранное"
                            }, color = if (favorite) ActiveGold else Muted, fontSize = 25.sp)
                        }
                    }
                },
                clock = if (tournamentScreen && match?.phase == "active") {
                    { MatchClock(match, model, compact = true) }
                } else null
            )
            key(activeRoute) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f)
                        .windowInsetsPadding(SystemInsets.only(WindowInsetsSides.Bottom))
                        .imePadding().clipToBounds().background(Ink).reveal(activeRoute),
                    contentAlignment = Alignment.TopCenter
                ) {
                    pages.SaveableStateProvider(activeRoute) {
                        if (model.loadingProfile || model.profileLoadError) {
                            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                if (model.loadingProfile) Text("Загружаем сохранение…", color = Paper)
                                else {
                                    Text("Не удалось прочитать сохранение", color = Paper)
                                    TextButton(onClick = model::retryProfileLoad) { Text("Повторить") }
                                    TextButton({ settings = true }) { Text("Настройки и восстановление") }
                                }
                            }
                        } else if (activeRoute == "home") {
                            HomeScreen(model.profile, model.favorites, match != null, ::navigate)
                        } else if (activeRoute == "history") {
                            Box(Modifier.widthIn(max = ContentWidth)) { Journal(model.profile.history) }
                        } else if (activeRoute == "missions") {
                            Box(Modifier.widthIn(max = ContentWidth)) { MissionScreen(model) { navigate("p:" + it.name) } }
                        } else Column(
                            modifier = Modifier.widthIn(max = ContentWidth).fillMaxSize()
                                .then(if (placingBet) Modifier else Modifier.verticalScroll(rememberScrollState()))
                                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = if (placingBet) 8.dp else 28.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            when {
                                game != null && wallet != null -> {
                                    if (tournamentGame && model.disconnected && !placingBet) PanelBox(color = Navy) {
                                        Text("Связь с ведущим потеряна", color = Scarlet)
                                        OutlinedButton(onClick = model::retryConnection, shape = Tile) { Text("Повторить подключение") }
                                    }
                                    val waitMessage = if (practiceGame) "Считаем результат…".takeIf { model.practicing } else if (tournamentGame) {
                                        "Ожидаем подтверждения ведущего…".takeIf { model.awaiting || model.disconnected }
                                    } else {
                                        "Сохраняем действие…".takeIf { model.savingPersonal }
                                    }
                                    var seen by remember(game) { mutableLongStateOf(wallet.roundsPlayed) }
                                    LaunchedEffect(wallet.roundsPlayed) {
                                        if (wallet.roundsPlayed > seen) wallet.outcome(game)?.let {
                                            if (it.number == wallet.roundsPlayed && it.stake.isNotEmpty() && it.paid.bi() > it.stake.bi()) audio.win()
                                        }
                                        seen = wallet.roundsPlayed
                                    }
                                    GameScreen(game, wallet, waitMessage,
                                        refill = if (activeRoute.startsWith("p:")) {
                                            { amount, done -> model.topUp(amount, done) }
                                        } else null,
                                        reconnect = if (tournamentGame && model.disconnected) model::retryConnection else null,
                                        now =
                                        { if (tournamentGame) model.tournamentTime else System.currentTimeMillis() },
                                        play = {
                                            if (it.kind != "start" || model.canStart()) {
                                                audio.play(game)
                                                if (practiceGame) model.updatePractice(it) else if (riseGame) model.playRise(it) else model.play(tournamentGame, it)
                                            }
                                        })
                                }
                                activeRoute == "rise" -> RiseScreen(model) { navigate("r:" + it.name) }
                                activeRoute == "career" -> CareerScreen(model) { navigate("p:" + it.name) }
                                activeRoute == "replay" -> Replays(model.profile.highlights)
                                activeRoute == "statistics" -> {
                                    Primary("Лучшие моменты") { navigate("replay") }
                                    Primary("Журнал раундов") { navigate("history") }
                                    StatisticsScreen(model.profile.statistics)
                                }
                                activeRoute == "practice" -> PracticeScreen(model) { navigate("d:" + it.name) }
                                activeRoute == "achievements" -> AchievementsScreen(
                                    model.profile.statistics, model.profile.rise.bestBalance, model.profile.rise.victories,
                                    missions.count { it.progress(model.profile.missions) == it.goal } +
                                        model.profile.daily.days.entries.sumOf { (day, progress) ->
                                            dailyMissions(day).count { it.progress(progress) == it.goal }
                                        })
                                activeRoute == "top" -> TopUp(model)
                                activeRoute == "credit" -> Credits(
                                    model.profile.wallet.balance, model.profile.loans, System::currentTimeMillis,
                                    waitMessage = "Сохраняем действие…".takeIf { model.savingPersonal },
                                    borrow = model::borrow, pay = model::pay
                                )
                                tournamentCredit && wallet != null && match?.phase == "active" -> {
                                    if (model.disconnected) PanelBox(color = Navy) {
                                        Text("Связь с ведущим потеряна", color = Scarlet)
                                        OutlinedButton(onClick = model::retryConnection, shape = Tile) { Text("Повторить подключение") }
                                    }
                                    Credits(
                                        wallet.balance, match.loans, { model.tournamentTime },
                                        waitMessage = "Ожидаем подтверждения ведущего…".takeIf { model.awaiting || model.disconnected },
                                        borrow = model::borrowInRoom, pay = model::payInRoom,
                                        balanceLabel = "БАЛАНС МАТЧА"
                                    )
                                }
                                activeRoute == "lan" -> LanScreen(
                                    model, open = { navigate("t:" + it.name) },
                                    openCredits = { navigate("lan-credit") }, leave = { confirm = true }
                                )
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(
            snack,
            Modifier.align(Alignment.BottomCenter)
                .windowInsetsPadding(SystemInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .imePadding().widthIn(max = ContentWidth)
        ) { data ->
            Snackbar(shape = Tile, containerColor = Ink, contentColor = Scarlet) {
                Text(data.visuals.message)
            }
        }
    }
}

@Composable
private fun TableHeader(title: String, home: Boolean, onBack: () -> Unit, action: @Composable () -> Unit, clock: (@Composable () -> Unit)?) {
    Surface(color = Navy, shadowElevation = 3.dp) {
        Box(
            Modifier.fillMaxWidth().windowInsetsPadding(SystemInsets.only(WindowInsetsSides.Top)),
            contentAlignment = Alignment.Center
        ) {
            Row(
                Modifier.widthIn(max = ContentWidth).fillMaxWidth().heightIn(min = 56.dp)
                    .padding(start = if (home) 16.dp else 6.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                if (home) Image(painterResource(R.drawable.clato_mark), null, Modifier.size(32.dp)) else IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Canvas(Modifier.size(22.dp).semantics { contentDescription = "Назад" }) {
                        val stroke = 2.dp.toPx()
                        val left = Offset(size.width * .19f, center.y)
                        drawLine(Paper, left, Offset(size.width * .85f, center.y), stroke, StrokeCap.Round)
                        drawLine(Paper, left, Offset(size.width * .48f, size.height * .21f), stroke, StrokeCap.Round)
                        drawLine(Paper, left, Offset(size.width * .48f, size.height * .79f), stroke, StrokeCap.Round)
                    }
                }
                Text(
                    title, Modifier.weight(1f).semantics { heading() },
                    color = Paper, fontSize = if (home) 23.sp else 19.sp, fontWeight = FontWeight.Bold,
                    lineHeight = 23.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    letterSpacing = (-0.5).sp
                )
                action()
                if (clock != null) clock()
            }
        }
    }
}

@Composable
internal fun PanelBox(modifier: Modifier = Modifier, color: Color = Panel, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().panelSurface(color).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
internal fun Caption(text: String, color: Color = Muted) =
    Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.9.sp)

@Composable
internal fun Section(text: String) = Text(
    text, Modifier.semantics { heading() }, color = Paper, fontSize = 20.sp, letterSpacing = (-0.4).sp, lineHeight = 26.sp,
    fontWeight = FontWeight.Bold
)

@Composable
internal fun Input(value: String, onChange: (String) -> Unit, label: String, keyboard: KeyboardType = KeyboardType.Number,
                   modifier: Modifier = Modifier.fillMaxWidth(), enabled: Boolean = true) {
    OutlinedTextField(value, onChange, modifier, enabled = enabled, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done), shape = Tile)
}

@Composable
internal fun Primary(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp).pressMotion(source),
        interactionSource = source, elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp), enabled = enabled, shape = Tile) {
        Text(text, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BalanceHero(balance: String, label: String = "ЛИЧНЫЙ БАЛАНС") {
    Box(Modifier.fillMaxWidth().panelSurface(Navy).clip(Tile)) {
        Canvas(Modifier.matchParentSize()) {
            val origin = Offset(size.width - 42.dp.toPx(), center.y)
            for (i in 1..4) drawCircle(Bronze.copy(alpha = .24f), (20 + i * 13).dp.toPx(), origin,
                style = androidx.compose.ui.graphics.drawscope.Stroke(1f))
        }
        Image(painterResource(R.drawable.chip_gold), null,
            Modifier.align(Alignment.CenterEnd).padding(end = 18.dp).size(48.dp))
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 80.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Caption(label, Muted)
            Text(balance.prettyChips(), modifier = Modifier.reveal(balance, 4), color = Paper,
                fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp,
                fontSize = when { balance.length > 16 -> 17.sp; balance.length > 9 -> 23.sp; else -> 32.sp },
                lineHeight = 36.sp)
            Text("виртуальные фишки", color = Muted, fontSize = 12.sp)
        }
    }
}

internal fun String.prettyChips(): String = if (startsWith('-')) "-" + drop(1).prettyChips()
    else reversed().chunked(3).joinToString(" ").reversed()

@Composable
private fun Shortcuts(inRoom: Boolean, open: (String) -> Unit) {
    val shortcuts = listOf(
        Triple("＋", "Пополнить", "top"),
        Triple("◇", "Кредиты", "credit"),
        Triple("⌁", if (inRoom) "В комнату" else "LAN-турнир", "lan")
    )
    BoxWithConstraints {
        val stack = maxWidth < 310.dp || LocalDensity.current.fontScale > 1.18f
        if (stack) Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            shortcuts.forEach { (icon, label, route) -> Shortcut(icon, label, Modifier.fillMaxWidth(), true) { open(route) } }
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            shortcuts.forEach { (icon, label, route) -> Shortcut(icon, label, Modifier.weight(1f), false) { open(route) } }
        }
    }
}

@Composable
private fun Shortcut(icon: String, label: String, modifier: Modifier, stacked: Boolean, action: () -> Unit) {
    Surface(onClick = action, modifier = modifier, shape = Tile,
        color = Navy, border = Edge) {
        if (stacked) Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(icon, color = Gold, fontSize = 21.sp)
            Text(label, color = Paper, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        } else Column(
            Modifier.heightIn(min = 62.dp).padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(icon, color = Gold, fontSize = 20.sp, lineHeight = 20.sp)
            Text(label, color = Paper, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
        }
    }
}

internal const val HOME_CATALOG_TAG = "home_catalog"

@Composable
private fun HomeScreen(profile: PersonalState, favorites: Set<String>, inRoom: Boolean, navigate: (String) -> Unit) {
    val wallet = profile.wallet
    val rewards = remember(profile.missions, profile.daily) { profile.availableRewards().sumOf { it.reward } }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var category by rememberSaveable { mutableIntStateOf(0) }
    val labels = listOf("Все", "★ Избранное", "Карты", "Аркады", "Стол")
    val games = remember(category, favorites) {
        Game.entries.filter { game ->
            val group = when (game) {
                Game.BLACKJACK, Game.BACCARAT, Game.DRAGON, Game.HILO, Game.POKER -> 2
                Game.SLOTS, Game.CRASH, Game.PLINKO, Game.MINES, Game.LIMBO -> 3
                else -> 4
            }
            category == 0 || category == group || (category == 1 && game.name in favorites)
        }
    }
    val open: (Game) -> Unit = { navigate("p:" + it.name) }
    BoxWithConstraints(Modifier.widthIn(max = ContentWidth).fillMaxSize()) {
        val compact = maxWidth < 362.dp || LocalDensity.current.fontScale >= 1.23f
        val rows = remember(compact, games) { games.chunked(if (compact) 1 else 2) }
        LazyColumn(
            Modifier.fillMaxSize().testTag(HOME_CATALOG_TAG),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "balance") { BalanceHero(wallet.balance) }
            item(key = "navigation") {
                Column(if (LocalLiteMode.current) Modifier else Modifier.animateContentSize(tween(210)),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ expanded = !expanded }, Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = Tile, contentPadding = PaddingValues(6.dp)) {
                            Text(if (expanded) "Свернуть ↑" else "Меню ↓")
                        }
                        Button({ navigate("missions") }, Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = Tile, contentPadding = PaddingValues(6.dp)) { Text("Испытания") }
                    }
                    if (expanded) {
                        Shortcuts(inRoom, navigate)
                        Primary("Карьера · уровень " + profile.level) { navigate("career") }
                        Primary("Подъём с нуля") { navigate("rise") }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton({ navigate("statistics") }, Modifier.weight(1f), shape = Tile,
                                contentPadding = PaddingValues(6.dp)) { Text("Статистика") }
                            OutlinedButton({ navigate("achievements") }, Modifier.weight(1f), shape = Tile,
                                contentPadding = PaddingValues(6.dp)) { Text("Достижения") }
                        }
                    }
                    if (rewards > 0) TextButton(onClick = { navigate("missions") }) {
                        Text("Можно забрать · ${rewards.toString().prettyChips()} фишек", color = Gold)
                    }
                    if (!expanded && inRoom) Primary("В комнату") { navigate("lan") }
                }
            }
            if (wallet.rounds.isNotEmpty()) item(key = "rounds") { OpenRounds(wallet.rounds, open) }
            item(key = "games") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()) {
                    Section("Игры")
                    TextButton(onClick = { navigate("practice") }) { Text("Тренировка") }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(labels.size) { index ->
                        FilterChip(category == index, { category = index }, shape = Tile, label = { Text(labels[index]) })
                    }
                }
            }
            if (rows.isEmpty()) item { Text("Нажмите ☆ вверху экрана игры, чтобы добавить её в избранное.", color = Muted) }
            items(rows, key = { it.first().name }, contentType = { "game-row" }) { games ->
                GameCatalogRow(games, compact, open)
            }
        }
    }
}

@Composable
private fun OpenRounds(rounds: List<Round>, open: (Game) -> Unit) {
    if (rounds.isNotEmpty()) PanelBox(color = Navy) {
        Section("Начатые раунды")
        rounds.forEach { round ->
            OutlinedButton(onClick = { open(round.game) }, shape = Tile, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Продолжить · ${round.game.title}")
            }
        }
    }
}

@Composable
private fun Catalog(rounds: List<Round>, open: (Game) -> Unit, allowed: Set<Game> = Game.entries.toSet()) {
    OpenRounds(rounds, open)
    Section("Игры")
    BoxWithConstraints {
        val columns = if (maxWidth < 330.dp || LocalDensity.current.fontScale >= 1.23f) 1 else 2
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Game.entries.filter { it in allowed }.chunked(columns).forEach { games ->
                GameCatalogRow(games, compact = columns == 1, open)
            }
        }
    }
}

@Composable
private fun GameCatalogRow(games: List<Game>, compact: Boolean, open: (Game) -> Unit) {
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        games.forEach { game ->
            GameCard(game, Modifier.weight(1f).fillMaxHeight(), compact) { open(game) }
        }
    }
}

@Composable
private fun GameCard(game: Game, modifier: Modifier, compact: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick, interactionSource = source, modifier = modifier.pressMotion(source), shape = Tile,
        color = Panel, border = Edge, shadowElevation = 3.dp
    ) {
        if (compact) Row(
            Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GameCover(game, Modifier.size(width = 88.dp, height = 55.dp), compact = true)
            GameCardCopy(game, Modifier.weight(1f))
        } else Column(Modifier.padding(7.dp)) {
            GameCover(game, Modifier.fillMaxWidth().aspectRatio(8f / 5f))
            GameCardCopy(game, Modifier.fillMaxWidth().heightIn(min = 84.dp).padding(horizontal = 6.dp, vertical = 9.dp))
        }
    }
}

@Composable
private fun GameCardCopy(game: Game, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(game.title, color = Paper, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
        Text(game.description, color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun TopUp(model: TableModel) {
    var amount by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val idle = !model.savingPersonal
    BalanceHero(model.profile.wallet.balance)
    PanelBox {
        Input(amount, { amount = it }, "Сумма в фишках", enabled = idle)
        Primary(if (idle) "Пополнить" else "Сохраняем…", idle && amount.chips() != null) {
            focus.clearFocus()
            model.topUp(amount) { amount = "" }
        }
    }
}

@Composable
private fun Credits(
    balance: String,
    loans: List<Loan>,
    clock: () -> Long,
    waitMessage: String?,
    borrow: (String, () -> Unit) -> Unit,
    pay: (Int, String?, () -> Unit) -> Unit,
    balanceLabel: String = "ЛИЧНЫЙ БАЛАНС"
) {
    var amount by rememberSaveable { mutableStateOf("") }
    val timeSource by rememberUpdatedState(clock)
    var now by remember { mutableLongStateOf(clock()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = timeSource()
            delay(1000)
        }
    }
    val focus = LocalFocusManager.current
    val idle = waitMessage == null
    val freeSlots = CREDIT_SLOTS - loans.size
    val limit = MAX_CREDIT.toString()
    val digits = amount.chips()
    val valid = digits != null && digits <= limit.bi()
    val canBorrow = idle && freeSlots > 0
    BalanceHero(balance, balanceLabel)
    PanelBox {
        Section("Взять кредит")
        Text("До ${limit.prettyChips()} фишек за один кредит. Проценты начисляются за полные минуты и не превышают сумму кредита.", color = Muted)
        Text("Свободных слотов · $freeSlots из $CREDIT_SLOTS", color = Gold)
        Input(amount, { amount = it }, "Сумма кредита", enabled = canBorrow)
        CreditAmounts(amount, canBorrow) { amount = it }
        if (amount.isNotBlank() && !valid) {
            Text("Введите целую сумму от 1 до ${limit.prettyChips()} фишек.", color = Scarlet, fontSize = 13.sp)
        }
        Primary("Получить фишки", canBorrow && valid) {
            focus.clearFocus()
            borrow(amount) { amount = "" }
        }
        if (waitMessage != null) Text(waitMessage, color = Gold, fontSize = 13.sp)
    }
    repeat(CREDIT_SLOTS) { slot ->
        val stored = loans.find { it.slot == slot }
        CreditSlot(slot, stored, now, idle) { payment, onSaved ->
            focus.clearFocus()
            pay(slot, payment, onSaved)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreditAmounts(selected: String, enabled: Boolean, choose: (String) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (preset in listOf(10_000, 50_000, MAX_CREDIT)) {
            val amount = preset.toString()
            FilterChip(selected == amount, shape = Tile, onClick = { choose(amount) },
                label = { Text(amount.prettyChips()) }, enabled = enabled)
        }
    }
}

@Composable
private fun CreditSlot(
    slot: Int,
    stored: Loan?,
    now: Long,
    idle: Boolean,
    pay: (String?, () -> Unit) -> Unit
) {
    val elapsed = stored?.let { (now - it.accruedThrough).coerceAtLeast(0) / Loan.MINUTE }
    var estimate by remember(stored) { mutableStateOf<Pair<Loan, String>?>(null) }
    LaunchedEffect(stored, elapsed) {
        if (stored != null) {
            val moment = now
            estimate = withContext(Dispatchers.Default) {
                val loan = stored.accrued(moment)
                val due = loan.due().toString()
                val display = if (due.length <= 24) due.prettyChips()
                    else "≈ ${due.first()},${due.substring(1, 4)}×10^${due.length - 1}"
                loan to display
            }
        }
    }
    var payment by rememberSaveable(slot, stored == null) { mutableStateOf("") }
    PanelBox(color = Navy) {
        val rate = Loan.rateForSlot(slot)
        Caption("КРЕДИТ ${slot + 1} · $rate% В МИНУТУ", Gold)
        if (stored == null) Text("Слот свободен", color = Muted)
        else {
            val (loan, display) = estimate ?: run {
                Text("Считаем проценты…", color = Muted)
                return@PanelBox
            }
            Section("$display фишек")
            Text(if (loan.capped) "Лимит процентов достигнут" else "До начисления · ${loan.secondsLeft(now)} с", color = Muted)
            Input(payment, { payment = it }, "Сумма частичного платежа", enabled = idle)
            PaymentButtons(
                partiallyEnabled = idle && payment.chips() != null,
                fullyEnabled = idle,
                partial = { pay(payment) { payment = "" } },
                full = { pay(null) { payment = "" } }
            )
        }
    }
}

@Composable
private fun PaymentButtons(partiallyEnabled: Boolean, fullyEnabled: Boolean, partial: () -> Unit, full: () -> Unit) {
    BoxWithConstraints {
        if (maxWidth < 284.dp || LocalDensity.current.fontScale > 1.2f) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                OutlinedButton(onClick = partial, shape = Tile, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = partiallyEnabled) {
                    Text("Погасить часть")
                }
                Primary("Погасить всё", fullyEnabled, onClick = full)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = partial, shape = Tile, modifier = Modifier.weight(1f).heightIn(min = 48.dp), enabled = partiallyEnabled) {
                    Text("Погасить часть")
                }
                Button(onClick = full, shape = Tile, modifier = Modifier.weight(1f).heightIn(min = 48.dp), enabled = fullyEnabled) {
                    Text("Погасить всё")
                }
            }
        }
    }
}

@Composable
private fun LanScreen(model: TableModel, open: (Game) -> Unit, openCredits: () -> Unit, leave: () -> Unit) {
    val match = model.match
    if (match == null) {
        var name by rememberSaveable { mutableStateOf(model.lastName) }
        var address by rememberSaveable { mutableStateOf(model.lastIp) }
        var searchRequested by remember { mutableStateOf(false) }
        val validName = name.trim().let { it.isNotEmpty() && it.length <= 24 && it.none(Char::isISOControl) }
        LaunchedEffect(Unit) {
            searchRequested = true
            model.discover()
        }
        PanelBox {
            LanIdentity(model)
            Input(name, { name = it.take(24) }, "Ник игрока", KeyboardType.Text)
            if (!validName) Text("Введите ник, чтобы войти в комнату или создать свою.", color = Muted, fontSize = 13.sp)
        }
        PanelBox(color = Navy) {
            Section("Комнаты в Wi‑Fi")
            OutlinedButton(
                shape = Tile, onClick = { searchRequested = true; model.discover() },
                enabled = !model.searching, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text(if (model.searching) "Поиск…" else "Найти комнаты в Wi‑Fi")
            }
            if (searchRequested && !model.searching && model.rooms.isEmpty()) {
                Text("Комнаты не найдены. Можно подключиться по IP ведущего.", color = Muted, fontSize = 13.sp)
            }
            model.rooms.forEach { found ->
                TextButton(onClick = { address = found.address; model.join(found.address, name) }, enabled = validName && !model.connecting) {
                    Text("${found.listing.host} · ${found.listing.players}/8 · ${found.address}")
                }
            }
            Input(address, { address = it }, "IPv4 ведущего", KeyboardType.Decimal)
            Primary(if (model.connecting) "Подключение…" else "Подключиться по IP",
                validName && address.isNotBlank() && !model.connecting) { model.join(address, name) }
            Text("Участники должны быть в одной локальной сети.", color = Muted, fontSize = 13.sp)
        }
        OutlinedButton(onClick = { model.create(name) }, shape = Tile, enabled = validName && !model.connecting,
            modifier = Modifier.fillMaxWidth()) { Text("Создать комнату") }
        return
    }
    PanelBox(color = Navy) {
        Caption(when (match.phase) { "lobby" -> "ЛОББИ"; "active" -> "МАТЧ ИДЁТ"; "ended" -> "МАТЧ ЗАВЕРШЁН"; else -> "МАТЧ ОТМЕНЁН" }, Gold)
        if (model.hosting && match.phase == "lobby") Text("Ваш IP · ${model.addresses.joinToString().ifBlank { "подключитесь к Wi‑Fi" }}", color = Muted)
        if (match.phase == "active" || match.phase == "ended") MatchClock(match, model)
        if (model.disconnected) {
            Text("Связь с ведущим потеряна", color = Scarlet)
            OutlinedButton(onClick = model::retryConnection, shape = Tile) { Text("Повторить подключение") }
        }
        if (match.phase == "lobby") {
            Text("${match.minutes} мин · ${match.starting.prettyChips()} фишек на игрока · ${match.roster.size}/8", color = Paper)
            if (model.hosting) {
                var minutes by rememberSaveable(match.room) { mutableStateOf(match.minutes.toString()) }
                var start by rememberSaveable(match.room) { mutableStateOf(match.starting) }
                Input(minutes, { minutes = it }, "Длительность в минутах")
                Input(start, { start = it }, "Стартовые фишки")
                OutlinedButton(onClick = { model.configure(minutes, start) }, shape = Tile,
                    modifier = Modifier.fillMaxWidth(), enabled = !model.configuringRoom) {
                    Text("Сохранить настройки")
                }
                Primary("Начать матч", !model.configuringRoom && match.roster.size >= 2) {
                    model.configure(minutes, start, startMatch = true)
                }
            }
        }
        if (match.phase == "ended") Section(if (match.winners.size == 1) "Победитель · ${match.winners.first()}"
            else "Ничья · ${match.winners.joinToString()}")
    }
    PanelBox {
        Section(if (match.phase == "lobby") "Участники" else "Таблица лидеров")
        if (match.phase == "active" || match.phase == "ended") {
            Text("Баланс за вычетом непогашенных кредитов и процентов", color = Muted, fontSize = 13.sp)
        }
        match.roster.forEach { player ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(lanAvatar(player.avatar) + " ")
                Text(player.name + if (match.name == player.name) " · вы" else "", color = Paper, modifier = Modifier.weight(1f))
                Text(player.balance.prettyChips(), color = Gold, modifier = Modifier.weight(1f, fill = false))
            }
        }
    }
    LanExtras(model,match)
    if (match.phase == "active" && Game.POKER in match.extras.rules.games) LanPokerPanel(model,match)
    if (match.phase == "active" && match.extras.rules.credits) {
        OutlinedButton(onClick = openCredits, shape = Tile, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("Кредиты матча")
        }
    }
    OutlinedButton(onClick = leave, shape = Tile, modifier = Modifier.fillMaxWidth()) { Text("Выйти из комнаты") }
    if (match.phase == "active") Catalog(match.wallet?.rounds.orEmpty(), open, match.extras.rules.games)
}

@Composable
private fun MatchClock(match: MatchView, model: TableModel, compact: Boolean = false) {
    fun remainingSeconds() = ((match.deadline - model.tournamentTime + 999) / 1000).coerceAtLeast(0)
    var remaining by remember(match.room, match.deadline) { mutableLongStateOf(remainingSeconds()) }
    LaunchedEffect(match.phase, match.room, match.deadline) {
        while (match.phase == "active") { remaining = remainingSeconds(); delay(100) }
    }
    val seconds = if (match.phase == "ended") 0 else remaining
    val stamp = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    Text(
        stamp, Modifier.widthIn(max = if (compact) 112.dp else ContentWidth),
        fontSize = when { !compact -> 32.sp; stamp.length > 8 -> 12.sp; else -> 16.sp },
        color = Gold, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold
    )
}

@Composable
private fun MissionScreen(model: TableModel, open: (Game) -> Unit) {
    val profile = model.profile
    val campaign = profile.daily
    val ready = remember(campaign, profile.missions) { profile.availableRewards() }
    val today = campaign.latestDay.coerceAtMost(29)
    var pastDay by rememberSaveable { mutableStateOf<Int?>(null) }
    val day = pastDay?.coerceIn(0, today) ?: today
    LaunchedEffect(campaign.latestDay) {
        while (true) {
            if (campaign.advance(java.time.LocalDate.now()).latestDay != campaign.latestDay || model.profile.career.current(java.time.LocalDate.now()) != model.profile.career) model.refreshDailyMissions()
            delay(30_000)
        }
    }
    LazyColumn(Modifier.fillMaxSize().testTag("missions_list"), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Section("30 дней испытаний")
            Text(if (campaign.latestDay < 30) "Сегодня день ${today + 1} из 30. Задания обновляются в полночь. Прогресс идёт в личной игре."
                else "Цепочка завершена. Соберите оставшиеся награды.", color = Muted)
            if (ready.isNotEmpty()) Primary("Забрать все · ${ready.sumOf { it.reward }.toString().prettyChips()} фишек",
                !model.savingPersonal, model::claimAll)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton({ pastDay = day - 1 }, enabled = day > 0) {
                    Text("←", Modifier.semantics { contentDescription = "Предыдущий день" }, fontSize = 24.sp)
                }
                TextButton({ pastDay = null }) { Text("День ${day + 1} / 30", color = Gold) }
                IconButton({ pastDay = (day + 1).takeIf { it < today } }, enabled = day < today) {
                    Text("→", Modifier.semantics { contentDescription = "Следующий день" }, fontSize = 24.sp)
                }
            }
            if (day != today) TextButton({ pastDay = null }) { Text("К последнему дню") }
        }
        items(dailyMissions(day), key = { it.id }) { mission ->
            MissionCard(model, mission, campaign.days[day] ?: MissionProgress(), open, day == campaign.latestDay)
        }
        item { Section("Постоянные испытания") }
        item { Weekly(model) }
        items(missions, key = { it.id }) { mission -> MissionCard(model, mission, profile.missions, open, true) }
    }
}

@Composable
private fun MissionCard(model: TableModel, mission: Mission, progress: MissionProgress, open: (Game) -> Unit, active: Boolean) {
    val count = mission.progress(progress)
    val claimed = mission.id in progress.claimed
    PanelBox {
        Section(mission.title)
        Text(mission.description, color = Paper)
        LinearProgressIndicator(progress = { count.toFloat() / mission.goal }, modifier = Modifier.fillMaxWidth(),
            color = if (count == mission.goal) Green else Gold, trackColor = Line)
        Text("$count / ${mission.goal} · Награда ${mission.reward} фишек", color = Gold)
        when {
            claimed -> Text("✓ Награда получена", color = Green)
            count == mission.goal -> Primary("Забрать награду", !model.savingPersonal) { model.claimMission(mission.id) }
            !active -> Text("День завершён", color = Muted)
            mission.game != null -> OutlinedButton({ open(mission.game) }, shape = Tile) { Text("Играть · ${mission.game.title}") }
        }
    }
}

@Composable
private fun PracticeScreen(model: TableModel, open: (Game) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    PanelBox(color = Navy) {
        Caption("УЧЕБНЫЙ БАЛАНС", Gold)
        Section("${model.practice.balance.prettyChips()} фишек")
        Text("Все игры с обычными правилами. Баланс, статистика и испытания профиля не меняются. При полном перезапуске приложения тренировка начинается заново.", color = Muted)
        OutlinedButton({ confirm = true }, shape = Tile, enabled = !model.practicing) { Text("Сбросить тренировку") }
    }
    Catalog(model.practice.rounds, open)
    if (confirm) AlertDialog(
        shape = Tile,
        onDismissRequest = { confirm = false },
        title = { Text("Начать заново?") },
        text = { Text("Учебные раунды закроются, баланс вернётся к 10 000.") },
        confirmButton = { TextButton({ model.resetPractice(); confirm = false }, enabled = !model.practicing) { Text("Сбросить") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Отмена") } })
}

@Composable
private fun RiseScreen(model: TableModel, open: (Game) -> Unit) {
    val rise = model.profile.rise
    var abandon by remember { mutableStateOf(false) }
    PanelBox {
        Section("100 → 10 000")
        Text("Начните со 100 фишек и дойдите до 10 000. У попытки собственный баланс. Кредиты, пополнения и награды миссий доступны в обычной одиночной игре.", color = Paper)
        Text("Рекорд · ${rise.bestBalance.prettyChips()} фишек · Побед ${rise.victories} · Попыток ${rise.attempts}", color = Gold)
        Text(when (rise.status) {
            "active" -> "Попытка продолжается. Для завершения закройте все активные раунды."
            "won" -> "Цель достигнута!"
            "lost" -> "Фишки закончились. Можно начать заново."
            "abandoned" -> "Попытка завершена. Можно начать заново."
            else -> "Готовы начать?"
        }, color = Paper)
        if (rise.status != "active") Primary("Начать попытку", !model.savingPersonal) { model.startRise() }
        else {
            LinearProgressIndicator(progress = { rise.wallet.balance.bi().min(RISE_GOAL.bi()).toFloat() / 10000f },
                modifier = Modifier.fillMaxWidth(), color = Green, trackColor = Line)
            Text("Баланс попытки · ${rise.wallet.balance.prettyChips()} фишек", color = Gold)
            OutlinedButton(onClick = { abandon = true }, shape = Tile, enabled = !model.savingPersonal) { Text("Завершить попытку") }
        }
    }
    if (rise.status == "active") Catalog(rise.wallet.rounds, open)
    if (abandon) AlertDialog(
        shape = Tile,
        onDismissRequest = { abandon = false }, title = { Text("Завершить попытку?") },
        text = { Text("Текущая попытка будет завершена. Рекорд сохранится, следующая начнётся со 100 фишек.") },
        confirmButton = { TextButton(onClick = { abandon = false; model.abandonRise() }) { Text("Завершить") } },
        dismissButton = { TextButton(onClick = { abandon = false }) { Text("Продолжить") } }
    )
}
