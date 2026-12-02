package com.elizier.geometryduel

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.*
import kotlin.random.Random

class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {

    private var thread: Thread? = null
    @Volatile private var running = false

    private var W = 1280f
    private var H = 720f

    enum class State { LOBBY, PLAYING, ROUND_OVER, GAME_OVER }
    private var state = State.LOBBY
    private var stateTimer = 0f

    private var selectedPlayers = 2
    private var selectedMap = 0

    private val MAX_ROUNDS = 3
    private var currentRound = 1
    private var roundTime = 60f
    private var winnerMsg = ""

    private val COL_BG = Color.parseColor("#0D0D14")
    private val COL_P1 = Color.parseColor("#00FFFF")
    private val COL_P2 = Color.parseColor("#FF3366")
    private val COL_P3 = Color.parseColor("#AAFF44")
    private val COL_P4 = Color.parseColor("#FFAA00")
    private val COL_ORB = Color.parseColor("#FFE633")
    private val playerColors = intArrayOf(COL_P1, COL_P2, COL_P3, COL_P4)

    data class Player(
        var x: Float, var y: Float,
        val color: Int,
        var score: Int = 0,
        var stamina: Float = 100f,
        var isPulling: Boolean = false,
        var isBot: Boolean = false,
        var radius: Float = 32f,
        var rot: Float = 0f,
        var repelCd: Float = 0f
    )

    data class Orb(
        var x: Float, var y: Float,
        var vx: Float = 0f, var vy: Float = 0f,
        var radius: Float = 18f,
        var protect: Float = 1.2f
    )

    private val players = mutableListOf<Player>()
    private var orb = Orb(0f, 0f)

    data class TouchZone(
        var joyCx: Float = 0f, var joyCy: Float = 0f, var joyR: Float = 70f,
        var joyActive: Boolean = false, var joyId: Int = -1,
        var joyKnobX: Float = 0f, var joyKnobY: Float = 0f,
        var pullRect: RectF = RectF(),
        var repelRect: RectF = RectF(),
        var pullPressed: Boolean = false
    )
    private val zones = Array(4) { TouchZone() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val mapNames = arrayOf("Clássico", "Pilares", "Muro")

    init {
        holder.addCallback(this)
        isFocusable = true
    }

    fun resume() {
        running = true
        thread = Thread(this).also { it.start() }
    }

    fun pause() {
        running = false
        try { thread?.join(300) } catch (_: Exception) {}
        thread = null
    }

    override fun surfaceCreated(holder: SurfaceHolder) { resume() }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        W = width.toFloat(); H = height.toFloat(); layoutControls()
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) { pause() }

    private fun layoutControls() {
        val margin = 90f; val joyR = 75f
        zones[0].apply {
            joyCx = margin + joyR; joyCy = H - margin - joyR; this.joyR = joyR
            joyKnobX = joyCx; joyKnobY = joyCy
            pullRect.set(30f, H - 280f, 130f, H - 200f)
            repelRect.set(150f, H - 280f, 250f, H - 200f)
        }
        zones[1].apply {
            joyCx = W - margin - joyR; joyCy = H - margin - joyR; this.joyR = joyR
            joyKnobX = joyCx; joyKnobY = joyCy
            pullRect.set(W - 250f, H - 280f, W - 150f, H - 200f)
            repelRect.set(W - 130f, H - 280f, W - 30f, H - 200f)
        }
        zones[2].apply {
            joyCx = margin + joyR; joyCy = margin + joyR; this.joyR = joyR * 0.85f
            joyKnobX = joyCx; joyKnobY = joyCy
            pullRect.set(30f, 120f, 120f, 190f)
            repelRect.set(140f, 120f, 230f, 190f)
        }
        zones[3].apply {
            joyCx = W - margin - joyR; joyCy = margin + joyR; this.joyR = joyR * 0.85f
            joyKnobX = joyCx; joyKnobY = joyCy
            pullRect.set(W - 230f, 120f, W - 140f, 190f)
            repelRect.set(W - 120f, 120f, W - 30f, 190f)
        }
    }

    override fun run() {
        var last = System.nanoTime()
        while (running) {
            val now = System.nanoTime()
            val dt = ((now - last) / 1_000_000_000f).coerceAtMost(0.033f)
            last = now
            update(dt)
            drawFrame()
        }
    }

    private fun update(dt: Float) {
        stateTimer += dt
        when (state) {
            State.PLAYING -> {
                handleInput(dt)
                updateBots(dt)
                updatePhysics(dt)
                checkScoring()
                roundTime -= dt
                if (roundTime <= 0f) {
                    if (currentRound < MAX_ROUNDS) {
                        state = State.ROUND_OVER; stateTimer = 0f
                    } else {
                        state = State.GAME_OVER; stateTimer = 0f
                        val best = players.maxByOrNull { it.score }
                        winnerMsg = if (players.count { it.score == best?.score } > 1) "EMPATE!"
                        else "P${'$'}{players.indexOf(best) + 1} VENCEU!"
                    }
                }
            }
            else -> {}
        }
    }

    private fun startMatch() {
        players.clear()
        val humanCount = selectedPlayers.coerceIn(1, 4)
        val positions = listOf(
            Pair(0.18f, 0.5f), Pair(0.82f, 0.5f),
            Pair(0.5f, 0.2f), Pair(0.5f, 0.8f)
        )
        for (i in 0 until humanCount) {
            val (fx, fy) = positions[i]
            players.add(Player(x = W * fx, y = H * fy, color = playerColors[i], isBot = false))
        }
        if (humanCount == 1) {
            players.add(Player(x = W * 0.82f, y = H * 0.5f, color = playerColors[1], isBot = true))
        }
        currentRound = 1; roundTime = 60f
        resetRound()
        state = State.PLAYING; stateTimer = 0f
    }

    private fun resetRound() {
        val positions = listOf(
            Pair(0.18f, 0.5f), Pair(0.82f, 0.5f),
            Pair(0.5f, 0.22f), Pair(0.5f, 0.78f)
        )
        players.forEachIndexed { i, p ->
            val (fx, fy) = positions.getOrElse(i) { Pair(0.5f, 0.5f) }
            p.x = W * fx; p.y = H * fy
            p.stamina = 100f; p.isPulling = false; p.repelCd = 0f
        }
        orb = Orb(W / 2, H / 2, Random.nextFloat() * 200 - 100, Random.nextFloat() * 120 - 60, protect = 1.3f)
    }

    private fun handleInput(dt: Float) {
        val speed = 480f
        players.forEachIndexed { i, p ->
            if (p.isBot) return@forEachIndexed
            val z = zones.getOrNull(i) ?: return@forEachIndexed
            if (z.joyActive) {
                val dx = z.joyKnobX - z.joyCx
                val dy = z.joyKnobY - z.joyCy
                val len = hypot(dx, dy)
                if (len > 8f) {
                    p.x += (dx / z.joyR) * speed * dt
                    p.y += (dy / z.joyR) * speed * dt
                }
            }
            p.isPulling = z.pullPressed && p.stamina > 0
            if (p.isPulling) {
                p.stamina = (p.stamina - 35f * dt).coerceAtLeast(0f)
                p.rot += 14f * dt
            } else {
                p.stamina = (p.stamina + 18f * dt).coerceAtMost(100f)
                p.rot += 1.5f * dt
            }
            p.repelCd = (p.repelCd - dt).coerceAtLeast(0f)
            p.x = p.x.coerceIn(p.radius + 10, W - p.radius - 10)
            p.y = p.y.coerceIn(p.radius + 10, H - p.radius - 180)
        }
    }

    private fun updateBots(dt: Float) {
        val speed = 380f
        players.filter { it.isBot }.forEach { bot ->
            val dx = orb.x - bot.x; val dy = orb.y - bot.y
            val dist = hypot(dx, dy)
            if (dist > 10f) {
                bot.x += (dx / dist) * speed * dt
                bot.y += (dy / dist) * speed * dt
            }
            bot.isPulling = dist < 280f && bot.stamina > 15f
            if (bot.isPulling) bot.stamina -= 30f * dt
            else bot.stamina = (bot.stamina + 16f * dt).coerceAtMost(100f)
            bot.repelCd = (bot.repelCd - dt).coerceAtLeast(0f)
            if (bot.repelCd <= 0f && bot.stamina >= 25f && Random.nextFloat() < 0.008f) {
                applyRepel(bot); bot.stamina -= 25f; bot.repelCd = 1.2f
            }
            bot.x = bot.x.coerceIn(bot.radius + 10, W - bot.radius - 10)
            bot.y = bot.y.coerceIn(bot.radius + 10, H - bot.radius - 180)
        }
    }

    private fun applyRepel(p: Player) {
        val force = 1300f; val rad = 210f
        val dOrb = hypot(orb.x - p.x, orb.y - p.y)
        if (dOrb < rad && dOrb > 1f) {
            orb.vx += (orb.x - p.x) / dOrb * force
            orb.vy += (orb.y - p.y) / dOrb * force
        }
        players.filter { it !== p }.forEach { o ->
            val d = hypot(o.x - p.x, o.y - p.y)
            if (d < rad && d > 1f) {
                o.x += (o.x - p.x) / d * 50f
                o.y += (o.y - p.y) / d * 50f
            }
        }
    }

    private fun updatePhysics(dt: Float) {
        if (orb.protect > 0) orb.protect -= dt
        players.forEach { p ->
            if (p.isPulling) {
                val dx = p.x - orb.x; val dy = p.y - orb.y
                val d = hypot(dx, dy).coerceAtLeast(1f)
                orb.vx += dx / d * 1550f * dt
                orb.vy += dy / d * 1550f * dt
            }
        }
        orb.x += orb.vx * dt; orb.y += orb.vy * dt
        orb.vx *= (1f - 0.35f * dt); orb.vy *= (1f - 0.35f * dt)
        val bottom = H - 190f
        if (orb.x < orb.radius || orb.x > W - orb.radius) {
            orb.vx *= -1; orb.x = orb.x.coerceIn(orb.radius, W - orb.radius)
        }
        if (orb.y < orb.radius || orb.y > bottom) {
            orb.vy *= -1; orb.y = orb.y.coerceIn(orb.radius, bottom)
        }
        if (selectedMap == 1) {
            listOf(Pair(0.35f, 0.3f), Pair(0.35f, 0.7f), Pair(0.65f, 0.3f), Pair(0.65f, 0.7f)).forEach { (fx, fy) ->
                val cx = W * fx; val cy = H * fy; val pr = 36f
                val dx = orb.x - cx; val dy = orb.y - cy
                val d = hypot(dx, dy)
                if (d < pr + orb.radius && d > 0.1f) {
                    val nx = dx / d; val ny = dy / d
                    orb.x = cx + nx * (pr + orb.radius)
                    orb.y = cy + ny * (pr + orb.radius)
                    val vn = orb.vx * nx + orb.vy * ny
                    if (vn < 0) { orb.vx -= 2 * vn * nx; orb.vy -= 2 * vn * ny }
                }
            }
        }
    }

    private fun checkScoring() {
        if (orb.protect > 0) return
        players.forEach { p ->
            if (hypot(orb.x - p.x, orb.y - p.y) < p.radius + orb.radius) {
                p.score++; resetRound(); return
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val index = event.actionIndex
        val id = event.getPointerId(index)
        val x = event.getX(index)
        val y = event.getY(index)

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (state == State.LOBBY) { handleLobbyTouch(x, y); return true }
                if (state == State.ROUND_OVER || state == State.GAME_OVER) {
                    if (stateTimer > 0.4f) {
                        if (state == State.ROUND_OVER) {
                            currentRound++; roundTime = 60f; resetRound(); state = State.PLAYING
                        } else state = State.LOBBY
                    }
                    return true
                }
                if (state == State.PLAYING) {
                    players.forEachIndexed { i, p ->
                        if (p.isBot) return@forEachIndexed
                        val z = zones[i]
                        if (!z.joyActive && hypot(x - z.joyCx, y - z.joyCy) < z.joyR + 40) {
                            z.joyActive = true; z.joyId = id; updateJoy(z, x, y); return true
                        }
                        if (z.pullRect.contains(x, y)) { z.pullPressed = true; return true }
                        if (z.repelRect.contains(x, y) && p.repelCd <= 0 && p.stamina >= 25) {
                            applyRepel(p); p.stamina -= 25; p.repelCd = 0.9f; return true
                        }
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val px = event.getX(i); val py = event.getY(i)
                    zones.forEach { z -> if (z.joyActive && z.joyId == pid) updateJoy(z, px, py) }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                zones.forEach { z ->
                    if (z.joyId == id) {
                        z.joyActive = false; z.joyId = -1
                        z.joyKnobX = z.joyCx; z.joyKnobY = z.joyCy
                    }
                }
                zones.forEach { it.pullPressed = false }
            }
        }
        return true
    }

    private fun updateJoy(z: TouchZone, x: Float, y: Float) {
        var dx = x - z.joyCx; var dy = y - z.joyCy
        val len = hypot(dx, dy)
        if (len > z.joyR) { dx = dx / len * z.joyR; dy = dy / len * z.joyR }
        z.joyKnobX = z.joyCx + dx; z.joyKnobY = z.joyCy + dy
    }

    private fun handleLobbyTouch(x: Float, y: Float) {
        val btnW = 100f; val startX = W / 2 - 220f
        for (i in 1..4) {
            val bx = startX + (i - 1) * 120f
            if (x in bx..(bx + btnW) && y in (H * 0.42f)..(H * 0.42f + 70f)) {
                selectedPlayers = i; return
            }
        }
        val mapY = H * 0.58f
        for (i in mapNames.indices) {
            val bx = W / 2 - 180f + i * 130f
            if (x in bx..(bx + 110f) && y in mapY..(mapY + 55f)) {
                selectedMap = i; return
            }
        }
        if (x in (W / 2 - 140f)..(W / 2 + 140f) && y in (H * 0.75f)..(H * 0.75f + 70f)) {
            startMatch()
        }
    }

    private fun drawFrame() {
        val canvas = holder.lockCanvas() ?: return
        try {
            canvas.drawColor(COL_BG)
            when (state) {
                State.LOBBY -> drawLobby(canvas)
                else -> {
                    drawArena(canvas); drawEntities(canvas); drawHud(canvas)
                    if (state == State.PLAYING) drawControls(canvas)
                    if (state == State.ROUND_OVER || state == State.GAME_OVER) drawOverlay(canvas)
                }
            }
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }

    private fun drawLobby(c: Canvas) {
        textPaint.textSize = 48f; textPaint.color = Color.WHITE
        c.drawText("GEOMETRY DUEL", W / 2, H * 0.18f, textPaint)
        textPaint.textSize = 22f; textPaint.color = Color.parseColor("#88CCFF")
        c.drawText("JOGADORES", W / 2, H * 0.32f, textPaint)
        for (i in 1..4) {
            val bx = W / 2 - 220f + (i - 1) * 120f; val by = H * 0.42f
            paint.style = Paint.Style.FILL
            paint.color = if (selectedPlayers == i) Color.parseColor("#004455") else Color.parseColor("#1A1A28")
            c.drawRoundRect(bx, by, bx + 100f, by + 70f, 12f, 12f, paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f
            paint.color = if (selectedPlayers == i) COL_P1 else Color.parseColor("#445566")
            c.drawRoundRect(bx, by, bx + 100f, by + 70f, 12f, 12f, paint)
            textPaint.textSize = 28f; textPaint.color = Color.WHITE
            c.drawText("$i", bx + 50f, by + 46f, textPaint)
        }
        textPaint.textSize = 22f; textPaint.color = Color.parseColor("#88CCFF")
        c.drawText("MAPA", W / 2, H * 0.55f, textPaint)
        mapNames.forEachIndexed { i, name ->
            val bx = W / 2 - 180f + i * 130f; val by = H * 0.58f
            paint.style = Paint.Style.FILL
            paint.color = if (selectedMap == i) Color.parseColor("#003344") else Color.parseColor("#1A1A28")
            c.drawRoundRect(bx, by, bx + 110f, by + 55f, 10f, 10f, paint)
            paint.style = Paint.Style.STROKE
            paint.color = if (selectedMap == i) COL_P1 else Color.parseColor("#445566")
            c.drawRoundRect(bx, by, bx + 110f, by + 55f, 10f, 10f, paint)
            textPaint.textSize = 16f; textPaint.color = Color.WHITE
            c.drawText(name, bx + 55f, by + 35f, textPaint)
        }
        val px = W / 2 - 140f; val py = H * 0.75f
        paint.style = Paint.Style.FILL; paint.color = Color.parseColor("#006677")
        c.drawRoundRect(px, py, px + 280f, py + 70f, 14f, 14f, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f; paint.color = COL_P1
        c.drawRoundRect(px, py, px + 280f, py + 70f, 14f, 14f, paint)
        textPaint.textSize = 30f; textPaint.color = Color.WHITE
        c.drawText("JOGAR", W / 2, py + 46f, textPaint)
        textPaint.textSize = 14f; textPaint.color = Color.parseColor("#667788")
        c.drawText("1 jogador = vs Bot   |   2-4 = multi local", W / 2, H - 40f, textPaint)
    }

    private fun drawArena(c: Canvas) {
        paint.style = Paint.Style.FILL; paint.color = Color.parseColor("#333344")
        for (i in 0 until 40) {
            c.drawCircle(((i * 97) % W.toInt()).toFloat(), ((i * 53) % H.toInt()).toFloat(), 1.5f, paint)
        }
        if (selectedMap == 1) {
            listOf(Pair(0.35f, 0.3f), Pair(0.35f, 0.7f), Pair(0.65f, 0.3f), Pair(0.65f, 0.7f)).forEach { (fx, fy) ->
                paint.color = Color.parseColor("#2A2A40")
                c.drawCircle(W * fx, H * fy, 36f, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f; paint.color = Color.parseColor("#556677")
                c.drawCircle(W * fx, H * fy, 36f, paint)
                paint.style = Paint.Style.FILL
            }
        }
    }

    private fun drawEntities(c: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#44FFE633")
        c.drawCircle(orb.x, orb.y, orb.radius + 6, paint)
        paint.color = COL_ORB
        c.drawCircle(orb.x, orb.y, orb.radius, paint)
        players.forEach { p ->
            paint.color = Color.argb(80, Color.red(p.color), Color.green(p.color), Color.blue(p.color))
            c.drawCircle(p.x, p.y, p.radius + 4, paint)
            paint.color = p.color; paint.style = Paint.Style.STROKE; paint.strokeWidth = 4f
            c.drawCircle(p.x, p.y, p.radius, paint)
            paint.style = Paint.Style.FILL
            if (p.isPulling) {
                paint.color = Color.argb(160, Color.red(p.color), Color.green(p.color), Color.blue(p.color))
                paint.strokeWidth = 4f
                c.drawLine(p.x, p.y, orb.x, orb.y, paint)
            }
        }
    }

    private fun drawHud(c: Canvas) {
        textPaint.textSize = 20f; textPaint.color = Color.WHITE; textPaint.textAlign = Paint.Align.CENTER
        c.drawText("ROUND $currentRound/$MAX_ROUNDS  •  ${'$'}{roundTime.toInt()}s", W / 2, 36f, textPaint)
        players.forEachIndexed { i, p ->
            val left = i % 2 == 0; val top = i < 2
            val x = if (left) 30f else W - 180f
            val y = if (top) 55f else 100f
            textPaint.textSize = 18f; textPaint.color = p.color
            textPaint.textAlign = if (left) Paint.Align.LEFT else Paint.Align.RIGHT
            val label = if (p.isBot) "BOT" else "P${'$'}{i + 1}"
            c.drawText("$label  ${'$'}{p.score}", if (left) x else W - 30f, y, textPaint)
            paint.style = Paint.Style.FILL; paint.color = Color.parseColor("#222233")
            val barX = if (left) x else W - 160f
            c.drawRect(barX, y + 8, barX + 130f, y + 16, paint)
            paint.color = p.color
            c.drawRect(barX, y + 8, barX + 130f * (p.stamina / 100f), y + 16, paint)
        }
        textPaint.textAlign = Paint.Align.CENTER
    }

    private fun drawControls(c: Canvas) {
        players.forEachIndexed { i, p ->
            if (p.isBot) return@forEachIndexed
            val z = zones[i]
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f
            paint.color = Color.argb(120, Color.red(p.color), Color.green(p.color), Color.blue(p.color))
            c.drawCircle(z.joyCx, z.joyCy, z.joyR, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(100, Color.red(p.color), Color.green(p.color), Color.blue(p.color))
            c.drawCircle(z.joyKnobX, z.joyKnobY, 28f, paint)
            paint.color = Color.argb(80, Color.red(p.color), Color.green(p.color), Color.blue(p.color))
            c.drawRoundRect(z.pullRect, 10f, 10f, paint)
            c.drawRoundRect(z.repelRect, 10f, 10f, paint)
            textPaint.textSize = 16f; textPaint.color = p.color
            c.drawText("PULL", z.pullRect.centerX(), z.pullRect.centerY() + 6, textPaint)
            c.drawText("REPEL", z.repelRect.centerX(), z.repelRect.centerY() + 6, textPaint)
        }
    }

    private fun drawOverlay(c: Canvas) {
        paint.color = Color.argb(170, 0, 0, 0)
        c.drawRect(0f, 0f, W, H, paint)
        textPaint.textSize = 36f; textPaint.color = Color.WHITE
        if (state == State.ROUND_OVER) {
            c.drawText("FIM DO ROUND $currentRound", W / 2, H / 2 - 30, textPaint)
            textPaint.textSize = 20f
            c.drawText("Toca para continuar", W / 2, H / 2 + 30, textPaint)
        } else {
            c.drawText(winnerMsg, W / 2, H / 2 - 30, textPaint)
            textPaint.textSize = 20f
            c.drawText("Toca para voltar ao Lobby", W / 2, H / 2 + 30, textPaint)
        }
    }
}
