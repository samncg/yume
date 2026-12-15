package com.yume.app.debug

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.util.Log
import com.yume.app.engine.DrawingEngine
import com.yume.app.engine.DrawingSession
import com.yume.app.engine.FigureBody
import com.yume.app.engine.FigureRig
import com.yume.app.engine.Grab
import com.yume.app.engine.HandleKind
import com.yume.app.engine.Handle
import com.yume.app.engine.History
import com.yume.app.engine.InputEvent
import com.yume.app.engine.Joint
import com.yume.app.engine.Light3D
import com.yume.app.engine.LightType
import com.yume.app.engine.Object3D
import com.yume.app.engine.Poses
import com.yume.app.engine.Scene3D
import com.yume.app.engine.Scene3DRenderer
import com.yume.app.engine.SceneChoice
import com.yume.app.engine.Shape3D
import com.yume.app.engine.Tool
import com.yume.app.engine.V3
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The 3D scene, checked the way it is used: touches go in as the pen's
 * would, and what is checked is what they did. Also leaves pictures of the
 * figures, the lights and the handles beside the report (3d-*.png).
 */
internal object Scene3DHarness {
    private const val BG = 0xFFFFFFFF.toInt()
    private val out = StringBuilder()
    private var fails = 0

    private fun pass(ok: Boolean): String { if (!ok) fails++; return if (ok) "PASS" else "FAIL" }

    fun score(dir: File, view: (DrawingSession, Int, Int) -> Unit, pen: (DrawingSession) -> Unit): String {
        out.setLength(0)
        for ((name, part) in listOf<Pair<String, () -> Unit>>(
            "render" to { render() }, "figure" to { figure() }, "saved" to { saved() },
            "touch" to { touch(dir, view) }, "lights" to { lights(dir, view) }, "document" to { document(view, pen) }, "look" to { look(dir) }, "drag" to { dragging(view) }
        )) try {
            part()
        } catch (t: Throwable) {
            out.append("scene3d $name: FAIL (${t.javaClass.simpleName}: ${t.message})\n")
            Log.e("YumeHarness", "scene3d $name", t)
        }
        return out.toString()
    }

    private fun lum(c: Int) = ((c shr 16) and 255) + ((c shr 8) and 255) + (c and 255)

    private fun render() {
        val cube = Scene3D.create(Shape3D.Cube).copy(color = 0xFFC0C0C0.toInt())
        // The sun from behind and above: the shadow falls towards the camera.
        val sun = Light3D.fromAngles(200f, 50f, 0f, 0.3f, 0f).copy(soft = 0f)
        val base = Scene3D(objects = listOf(cube), grid = false, horizon = false, visible = true, lights = listOf(sun), targetY = 0.3f, distance = 3f)
        val w = 400
        val h = 300
        val r = Scene3DRenderer.render(base, w, h)
        fun at(b: Bitmap, x: Float, y: Float, z: Float): Int {
            val q = Scene3DRenderer.project(base, x, y, z, w, h) ?: return 0
            return b.getPixel(q[0].toInt().coerceIn(0, w - 1), q[1].toInt().coerceIn(0, h - 1))
        }
        val drawn = at(r, 0f, 0.3f, 0f) ushr 24 == 255
        val top = at(r, 0.05f, 0.6f, 0.05f)
        val front = at(r, 0f, 0.3f, 0.3f)
        val shade = at(r, 0.1f, 0f, 0.46f) ushr 24
        val bare = at(Scene3DRenderer.render(base.copy(shadows = false), w, h), 0.1f, 0f, 0.46f) ushr 24
        out.append("scene3d render: cube drawn ${pass(drawn)}, lit from above ${pass(lum(top) > lum(front) + 30)} (${lum(top)} > ${lum(front)}), " +
            "shadow ${pass(shade in 40..200)} (alpha $shade), no shadow when off ${pass(bare == 0)}\n")
        val q = Scene3DRenderer.project(base, 1.2f, 0f, -0.7f, w, h)
        val g = if (q == null) null else Scene3DRenderer.groundAt(base, q[0] / w, q[1] / h, w, h)
        val ground = g != null && abs(g[0] - 1.2f) < 0.02f && abs(g[1] + 0.7f) < 0.02f
        // Each light brightens the front of the cube on its own, in its colour; off, none of them does.
        val dark = base.copy(lights = emptyList(), ambient = 0.1f)
        fun front(l: Light3D) = at(Scene3DRenderer.render(dark.copy(lights = listOf(l)), w, h), 0f, 0.3f, 0.3f)
        val unlit = at(Scene3DRenderer.render(dark, w, h), 0f, 0.3f, 0.3f)
        val kinds = LightType.entries.map { t ->
            val l = Light3D.create(t).copy(x = 0.3f, y = 0.8f, z = 1.8f, tx = 0f, ty = 0.3f, tz = 0f, color = 0xFFFF4020.toInt())
            val c = front(l)
            lum(c) > lum(unlit) + 60 && ((c shr 16) and 255) > (c and 255) + 30 && abs(lum(front(l.copy(on = false))) - lum(unlit)) < 4
        }
        // A spot lights only inside its cone.
        val spot = Light3D.create(LightType.Spot).copy(x = 0f, y = 0.5f, z = 2.5f, tx = 2f, ty = 0.5f, tz = 0f, angle = 20f)
        val cone = abs(lum(front(spot)) - lum(unlit)) < 4 && lum(front(spot.copy(tx = 0f))) > lum(unlit) + 60
        out.append("scene3d: ground hit ${pass(ground)}, lights ${LightType.entries.zip(kinds).joinToString { (t, ok) -> "${t.label} ${pass(ok)}" }}, spot cone ${pass(cone)}\n")
    }

    private fun figure() {
        fun hand(pose: String, b: FigureBody) = FigureRig.joints(Poses.named(pose), b)[Joint.HandL.ordinal].origin.y
        val poses = FigureBody.entries.all { b -> hand("Stand", b) in 0.6f..1.0f && hand("T-pose", b) > 1.25f && hand("Jump", b) > 1.7f }
        // Both bodies are whole: one skin, drawn from head to foot, no holes inside the outline.
        val w = 400
        val h = 600
        val holes = FigureBody.entries.map { b ->
            val s = Scene3D(objects = listOf(Scene3D.create(Shape3D.Figure, 0f, 0f, b)), lights = listOf(), ambient = 1f, yaw = 10f, pitch = 4f, distance = 3.4f, targetY = 0.87f, grid = false, horizon = false, visible = true, shadows = false)
            val r = Scene3DRenderer.render(s, w, h)
            val mid = (0 until h).filter { y -> val q = Scene3DRenderer.project(s, 0f, 1.0f, 0f, w, h)!!; r.getPixel(q[0].toInt(), y) ushr 24 == 255 }
            // Down the middle: head to crotch without a gap.
            if (mid.isEmpty()) 999 else (mid.first()..mid.last()).count { it !in mid }
        }
        out.append("scene3d figure: poses ${pass(poses)}, bodies whole ${pass(holes.all { it == 0 })} $holes\n")
    }

    /** A scene with a bit of everything that is saved. */
    fun sample() = Scene3D(
        objects = listOf(
            Scene3D.create(Shape3D.Cube), Scene3D.create(Shape3D.Figure).copy(pose = Poses.named("Walk"), x = 1f, turn = 30f),
            Scene3D.create(Shape3D.Figure, -1f, 0f, FigureBody.Female).copy(guides = false)
        ),
        lights = LightType.entries.mapIndexed { i, t -> Light3D.create(t).copy(color = 0xFF102030.toInt() + i, strength = 0.5f + i, on = i != 2, angle = 33f, blend = 0.4f, width = 0.7f, height = 1.9f, soft = 0.3f, shadows = i != 1) },
        ambient = 0.42f, visible = true, opacity = 0.7f
    )

    private fun saved() {
        val sc = sample()
        val back = Scene3D.fromJson(org.json.JSONObject(sc.toJson().toString()))
        // As version 1.4 saved it: one light by two angles, poses without hands.
        val pose = FloatArray(Joint.OLD_POSE_SIZE).also { it[Joint.ElbowL.at] = 70f; it[Joint.HipR.at] = -30f }
        val old = org.json.JSONObject("""{"yaw":30,"pitch":12,"distance":4,"fov":40,"tx":0,"ty":0.9,"tz":0,"lightTurn":40,"lightHeight":50,"shadows":true,"grid":true,"gridSize":0.5,"horizon":true,"visible":true,"opacity":0.8,
            "objects":[{"shape":"Figure","x":0.5,"y":0,"z":0.2,"turn":20,"tip":0,"roll":0,"sx":1.75,"sy":1.75,"sz":1.75,"color":-2568252,"pose":${pose.joinToString(",", "[", "]")}},{"shape":"Cone","x":-1,"y":0,"z":0,"turn":0,"tip":0,"roll":0,"sx":0.6,"sy":0.8,"sz":0.6,"color":-1}]}""")
        val o = Scene3D.fromJson(old)
        val f = o?.objects?.getOrNull(0)
        val opened = o != null && o.objects.size == 2 && o.lights.size == 1 && o.lights[0].type == LightType.Sun && o.lights[0].on && o.lights[0].y > o.lights[0].ty &&
            f?.pose?.size == Joint.POSE_SIZE && f.pose!![Joint.ElbowL.at] == 70f && f.body == FigureBody.Male && f.x == 0.5f
        // Broken numbers do not break it.
        val bad = Scene3D.fromJson(org.json.JSONObject("""{"lights":[{"type":"Laser"},{"type":"Spot","angle":9999,"strength":-4},7],"objects":[{"shape":"Blob"},{"shape":"Cube","sx":0}]}"""))
        val safe = bad != null && bad.lights.all { it.angle <= Light3D.MAX_ANGLE && it.strength >= 0f } && bad.objects.all { it.sx > 0f }
        val drawn = o != null && Scene3DRenderer.render(o, 200, 150).width == 200
        out.append("scene3d saved: everything comes back ${pass(back == sc)}, a 1.4 scene opens ${pass(opened && drawn)}, broken data is safe ${pass(safe)}\n")
    }

    /** A session with a document seen at 1:1, and a finger for it. */
    private class Desk(view: (DrawingSession, Int, Int) -> Unit, val w: Int = 1200, val h: Int = 900) {
        val e = DrawingEngine(w, h).also { it.backgroundColor = BG; it.newLayer("BG") }
        val s = DrawingSession("s3d", "S", e, History()).also { it.sceneDp = 1.2f; view(it, w, h); it.runCommands() }

        fun run() { s.runInput(); s.runCommands() }
        fun down(x: Float, y: Float) { s.pushInput(InputEvent.Down(0, x, y, 1f, 0f, false, false)); run() }
        fun move(x: Float, y: Float) { s.pushInput(InputEvent.Move(0, floatArrayOf(x), floatArrayOf(y), floatArrayOf(1f), 0f)); run() }
        fun up() { s.pushInput(InputEvent.Up(0)); run() }
        fun tap(x: Float, y: Float) { down(x, y); up() }
        fun tap(h: Handle) = tap(h.x, h.y)
        fun drag(x0: Float, y0: Float, x1: Float, y1: Float, steps: Int = 8) {
            down(x0, y0)
            for (k in 1..steps) move(x0 + (x1 - x0) * k / steps, y0 + (y1 - y0) * k / steps)
            up()
        }
        fun drag(h: Handle, dx: Float, dy: Float) = drag(h.x, h.y, h.x + dx, h.y + dy)
        fun handle(k: HandleKind, i: Int? = null): Handle = s.sceneEditor.handles().all.firstOrNull { it.kind == k && (i == null || it.index == i) }
            ?: error("no $k handle for ${s.sceneEditor.choice}")
        fun obj(i: Int): Object3D = e.scene3d.objects[i]
        fun light(i: Int): Light3D = e.scene3d.lights[i]
        fun screen(p: V3): V3 = s.sceneEditor.handles().view.screen(p)!!
        fun picture(): Bitmap {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            c.drawColor(BG)
            s.scene3dOverlay(wait = true)?.let { c.drawBitmap(it, null, android.graphics.Rect(0, 0, w, h), null) }
            s.drawSceneHandles(c)
            return b
        }
    }

    private fun save(dir: File, name: String, b: Bitmap) = File(dir, "3d-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun touch(dir: File, view: (DrawingSession, Int, Int) -> Unit) {
        val d = Desk(view)
        val s = d.s
        s.addSceneObject(Shape3D.Figure); s.setSceneEditing(true); d.run()
        save(dir, "handles", d.picture())
        fun part(g: Grab): V3 { val o = d.obj(0); return com.yume.app.engine.SceneSolid.matrix(o).point(g.at(FigureRig.joints(o.pose, o.body))) }
        // Each end follows the finger, and the standing feet stay.
        val feet = part(Grab.FootL)
        val h0 = d.handle(HandleKind.Part, Grab.HandR.ordinal)
        d.drag(h0, -60f, -260f)
        val h1 = d.screen(part(Grab.HandR))
        val hand = hypot(h1.x - (h0.x - 60f), h1.y - (h0.y - 260f))
        val planted = (part(Grab.FootL) - feet).length()
        save(dir, "posed", d.picture())
        s.undo(); d.run()
        val knee = d.handle(HandleKind.Part, Grab.KneeL.ordinal)
        d.drag(knee, 30f, -120f)
        val k1 = d.screen(part(Grab.KneeL))
        val kneeOk = hypot(k1.x - knee.x - 30f, k1.y - knee.y + 120f)
        s.undo(); d.run()
        val hip = part(Grab.Hips).y
        d.drag(d.handle(HandleKind.Part, Grab.Hips.ordinal), 0f, 110f)
        val squat = hip - part(Grab.Hips).y
        val still = (part(Grab.FootL) - feet).length()
        save(dir, "squat", d.picture())
        s.undo(); d.run()
        val head0 = d.obj(0).pose!!.copyOf()
        d.drag(d.handle(HandleKind.Part, Grab.Head.ordinal), 50f, 0f)
        val looked = (Joint.Neck.at until Joint.Neck.at + 3).any { abs(d.obj(0).pose!![it] - head0[it]) > 5f } || (Joint.Head.at until Joint.Head.at + 3).any { abs(d.obj(0).pose!![it] - head0[it]) > 5f }
        s.undo(); d.run()
        val back = d.obj(0).pose!!.contentEquals(head0)
        out.append("scene3d posing: hand under the finger ${pass(hand < 25f)} (${hand.toInt()} px off), feet stay ${pass(planted < 0.03f)}, knee ${pass(kneeOk < 30f)} (${kneeOk.toInt()} px off), " +
            "hips down bends the knees ${pass(squat > 0.1f && still < 0.06f)} (%.2f m), head turns ${pass(looked)}, each one undone ${pass(back)}\n".format(squat))
        // A tapped dot shows rings for that part alone.
        d.tap(d.handle(HandleKind.Part, Grab.ElbowL.ordinal))
        val chosen = s.sceneEditor.choice.part == Grab.ElbowL && s.sceneEditor.handles().all.count { it.kind == HandleKind.Ring } == 3
        save(dir, "rings", d.picture())
        val p0 = d.obj(0).pose!!.copyOf()
        val ring = d.handle(HandleKind.Ring, 2)
        // From a near point of the ring, an eighth of the way round (where nothing lies over it).
        fun turn(r: Handle, pieces: Int): Boolean {
            val l = r.line!!
            for (i in 0 until com.yume.app.engine.SceneHandles.PIECES - pieces) {
                if (!(i..i + pieces).all { r.near!![it] }) continue
                val hit = s.sceneEditor.handles().hit(l[i * 2], l[i * 2 + 1], false)
                if (hit == null || hit.kind != r.kind || hit.index != r.index) continue
                d.down(l[i * 2], l[i * 2 + 1])
                for (k in 1..pieces) d.move(l[(i + k) * 2], l[(i + k) * 2 + 1])
                d.up()
                return true
            }
            return false
        }
        val grabbed = turn(ring, 9)
        val p1 = d.obj(0).pose!!
        val only = p0.indices.filter { abs(p0[it] - p1[it]) > 0.5f }
        val ringOk = grabbed && only.isNotEmpty() && only.all { it in Joint.ShoulderL.at until Joint.ShoulderL.at + 3 }
        s.undo(); d.run()
        s.resetScenePart(0); d.run()
        // Turn on the spot, move, lift, size.
        s.selectSceneObject(0); d.run()
        val t0 = d.obj(0).turn
        val spun = turn(d.handle(HandleKind.Ground), 9)
        val dTurn = abs(d.obj(0).turn - t0)
        val chest = d.screen(d.obj(0).let { V3(it.x, 0.72f, it.z) })
        // A body part without a dot near it: the thigh.
        val thigh = d.screen((part(Grab.Hips) + part(Grab.KneeR)) * 0.5f + (part(Grab.KneeR) - part(Grab.Hips)) * 0.08f)
        val o0 = d.obj(0)
        d.drag(thigh.x, thigh.y, thigh.x + 90f, thigh.y + 30f)
        val o1 = d.obj(0)
        val moved = hypot(o1.x - o0.x, o1.z - o0.z) > 0.15f && o1.y == 0f && o1.pose.contentEquals(o0.pose)
        d.drag(d.handle(HandleKind.Lift), 0f, -80f)
        val lifted = d.obj(0).y
        val tall = d.obj(0).sy
        d.drag(d.handle(HandleKind.Size), 40f, -40f)
        val grown = d.obj(0).sy
        out.append("scene3d rings: shown for the tapped part ${pass(chosen)}, turn only it ${pass(ringOk)} $only, turned on the spot ${pass(spun && dTurn in 30f..60f)} (${dTurn.toInt()}°); " +
            "moved along the ground ${pass(moved)} (from ${chest.x.toInt()}), lifted ${pass(lifted > 0.1f)}, sized ${pass(grown > tall * 1.2f)}\n")
        // Copy and delete, undone; two fingers put a drag back; looking round is no step.
        d.tap(d.handle(HandleKind.Copy))
        val copied = d.e.scene3d.objects.size == 2 && s.sceneEditor.choice == SceneChoice(1)
        d.tap(d.handle(HandleKind.Delete))
        val gone = d.e.scene3d.objects.size == 1
        s.undo(); d.run(); val two = d.e.scene3d.objects.size == 2
        s.undo(); d.run(); val one = d.e.scene3d.objects.size == 1 && abs(d.obj(0).sy - grown) < 1e-4f
        s.undo(); d.run(); val small = abs(d.obj(0).sy - tall) < 1e-4f && d.obj(0).y == lifted
        s.redo(); d.run(); val again = abs(d.obj(0).sy - grown) < 1e-4f
        val was = d.e.scene3d
        d.down(15f, 60f); d.move(90f, 60f)
        s.pushInput(InputEvent.CancelStroke); d.run()
        val cancelled = d.e.scene3d == was
        s.publishIfNeeded()
        s.undo(); d.run(); s.publishIfNeeded()
        val yaw = d.e.scene3d.yaw
        d.drag(15f, 60f, 115f, 60f); s.publishIfNeeded()
        val looks = abs(d.e.scene3d.yaw - yaw) > 10f && s.uiState.value.sceneCanRedo
        for (k in 1..5) s.updateSceneObject(0) { it.copy(sx = 0.6f + k * 0.05f) }
        d.run()
        s.undo(); d.run()
        val oneStep = abs(d.obj(0).sx - 0.85f) > 0.01f
        out.append("scene3d steps: copy ${pass(copied)}, delete ${pass(gone)}, undone one by one ${pass(two && one && small)}, redo ${pass(again)}, two fingers put it back ${pass(cancelled)}, " +
            "looking around is not a step ${pass(looks)}, a slider drag is one ${pass(oneStep)}\n")
        // Shapes: stretched by one side, turned about their middle.
        s.updateScene { Scene3D(visible = true) }; s.addSceneObject(Shape3D.Cube); d.run()
        val c0 = d.obj(0)
        val side = d.handle(HandleKind.Stretch, 1)
        d.drag(side, 0f, -90f)
        val c1 = d.obj(0)
        val stretched = c1.sy > c0.sy + 0.1f && c1.sx == c0.sx && c1.sz == c0.sz
        val mid0 = com.yume.app.engine.SceneSolid.matrix(c1).point(V3(0f, 0.5f, 0f))
        val turned = turn(d.handle(HandleKind.Ring, 0), 7)
        val c2 = d.obj(0)
        val mid1 = com.yume.app.engine.SceneSolid.matrix(c2).point(V3(0f, 0.5f, 0f))
        save(dir, "cube", d.picture())
        out.append("scene3d shapes: one side pulled ${pass(stretched)}, turned about the middle ${pass(turned && (mid1 - mid0).length() < 0.01f && c2 != c1)}\n")
    }

    private fun lights(dir: File, view: (DrawingSession, Int, Int) -> Unit) {
        val d = Desk(view)
        val s = d.s
        s.addSceneObject(Shape3D.Figure, FigureBody.Female); s.setSceneEditing(true); d.run()
        val n0 = d.e.scene3d.lights.size
        for (t in LightType.entries) { s.addSceneLight(t); d.run(); save(dir, "light-${t.name.lowercase()}", d.picture()) }
        val added = d.e.scene3d.lights.size == n0 + 4 && s.sceneEditor.choice.light == n0 + 3
        fun index(t: LightType) = n0 + t.ordinal
        // Tapped on the canvas: chosen.
        val spot = index(LightType.Spot)
        s.selectSceneLight(-1); d.run()
        d.tap(d.handle(HandleKind.Light, spot))
        val tapped = s.sceneEditor.choice == SceneChoice(light = spot)
        // Dragged: it goes along under the finger, and keeps its aim.
        val l0 = d.light(spot)
        val at = d.handle(HandleKind.Light, spot)
        d.drag(at, -70f, 40f)
        val l1 = d.light(spot)
        val now = d.screen(V3(l1.x, l1.y, l1.z))
        val moved = hypot(now.x - at.x + 70f, now.y - at.y - 40f) < 3f && l1.tx == l0.tx && l1.ty == l0.ty
        // Its foot on the ground moves it level.
        d.drag(d.handle(HandleKind.Foot), 60f, 10f)
        val l2 = d.light(spot)
        val level = l2.y == l1.y && hypot(l2.x - l1.x, l2.z - l1.z) > 0.1f
        // Aimed onto the figure's chest: the aim lands on its skin.
        val chest = d.screen(V3(d.obj(0).x, 1.25f, d.obj(0).z))
        val aim = d.handle(HandleKind.Aim)
        d.drag(aim.x, aim.y, chest.x, chest.y)
        val l3 = d.light(spot)
        val aimed = abs(l3.ty - 1.25f) < 0.12f && hypot(l3.tx - d.obj(0).x, l3.tz - d.obj(0).z) in 0.02f..0.3f
        val cone = d.handle(HandleKind.Cone)
        val c = d.screen(cone.world)
        d.drag(cone, (cone.x - c.x) * 0.5f, (cone.y - c.y) * 0.5f)
        val wider = d.light(spot).angle > l3.angle + 5f
        save(dir, "spot-aimed", d.picture())
        // The area light's corner, the sun's ball.
        s.selectSceneLight(index(LightType.Area)); d.run()
        val a0 = d.light(index(LightType.Area))
        val corner = d.handle(HandleKind.Corner)
        val ac = d.screen(V3(a0.x, a0.y, a0.z))
        d.drag(corner, (corner.x - ac.x) * 0.8f, (corner.y - ac.y) * 0.8f)
        val a1 = d.light(index(LightType.Area))
        val bigger = a1.width > a0.width * 1.2f && a1.height > a0.height * 1.2f
        s.selectSceneLight(index(LightType.Sun)); d.run()
        val sun = d.handle(HandleKind.Light, index(LightType.Sun))
        val s0 = d.light(index(LightType.Sun))
        d.drag(sun, 60f, 40f)
        val s1 = d.light(index(LightType.Sun))
        val sn = d.handle(HandleKind.Light, index(LightType.Sun))
        val rolled = hypot(sn.x - sun.x - 60f, sn.y - sun.y - 40f) < 4f && s1 != s0
        out.append("scene3d lights: added ${pass(added)}, tapped ${pass(tapped)}, dragged ${pass(moved)}, slid by its foot ${pass(level)}, aimed at the figure ${pass(aimed)} (%.2f %.2f %.2f), ".format(l3.tx, l3.ty, l3.tz) +
            "cone pulled wider ${pass(wider)}, area pulled bigger ${pass(bigger)}, sun rolled ${pass(rolled)}\n")
        // Buttons: off, copied, deleted; all of it undone.
        d.tap(d.handle(HandleKind.OnOff))
        val off = !d.light(index(LightType.Sun)).on
        d.tap(d.handle(HandleKind.Copy))
        val copy = d.e.scene3d.lights.size == n0 + 5
        d.tap(d.handle(HandleKind.Delete))
        val deleted = d.e.scene3d.lights.size == n0 + 4
        repeat(3) { s.undo() }; d.run()
        val undone = d.e.scene3d.lights.size == n0 + 4 && d.light(index(LightType.Sun)).on
        s.undo(); d.run()
        val sunBack = d.light(index(LightType.Sun)) == s0
        while (d.e.scene3d.lights.size < Scene3D.MAX_LIGHTS) { s.addSceneLight(LightType.Point); d.run() }
        s.addSceneLight(LightType.Point); d.run()
        val most = d.e.scene3d.lights.size == Scene3D.MAX_LIGHTS
        out.append("scene3d light buttons: off ${pass(off)}, copy ${pass(copy)}, delete ${pass(deleted)}, undo ${pass(undone && sunBack)}, at most ${Scene3D.MAX_LIGHTS} ${pass(most)}\n")
    }

    private fun document(view: (DrawingSession, Int, Int) -> Unit, pen: (DrawingSession) -> Unit) {
        val d = Desk(view, 600, 450)
        val e = d.e
        val s = d.s
        s.addSceneObject(Shape3D.Figure); d.run()
        val added = e.scene3d.objects.size == 1 && e.scene3d.visible
        val t0 = SystemClock.elapsedRealtime()
        val overlay = s.scene3dOverlay(wait = true)
        val ms = SystemClock.elapsedRealtime() - t0
        val layers = e.layers.size
        s.placeSceneOnLayer(); d.run(); s.runCommands()
        val placed = e.layers.size == layers + 1 && e.layers.any { it.name == "3D render" }
        var inked = 0
        e.compositeAll()
        for (y in 0 until d.h step 6) for (x in 0 until d.w step 6) if (e.compositePixel(x, y) != BG) inked++
        s.undo(); d.run()
        val undone = e.layers.size == layers
        val e2 = DrawingEngine(d.w, d.h)
        e2.loadExtras(e.extrasJson())
        out.append("scene3d doc: added ${pass(added)}, overlay ${pass(overlay != null)} ($ms ms at ${overlay?.width}x${overlay?.height}), " +
            "placed on a layer ${pass(placed && inked > 20)} ($inked), undo ${pass(undone)}, saved with the document ${pass(e2.scene3d == e.scene3d)}\n")
        // Painting keeps its own undo: a stroke, then 3D changes, then undo in and out of 3D.
        s.chooseTool(Tool.Brush); s.runCommands()
        pen(s)
        s.setBrushSize(14f); s.runCommands()
        d.drag(300f, 400f, 340f, 400f, 1)
        fun stroke(): Boolean { e.compositeAll(); return ((e.compositePixel(320, 400) shr 16) and 255) < 128 }
        val painted = stroke()
        s.setSceneEditing(true); s.addSceneObject(Shape3D.Cone); d.run()
        val n = e.scene3d.objects.size
        s.undo(); d.run()
        val sceneUndone = e.scene3d.objects.size == n - 1 && stroke()
        s.setSceneEditing(false); d.run()
        s.undo(); d.run()
        out.append("scene3d undo stays apart: stroke kept while 3D undoes ${pass(painted && sceneUndone)}, painting undo afterwards ${pass(!stroke() && e.scene3d.objects.size == n - 1)}\n")
    }

    /** A hand dragged about, frame by frame as on the screen: how long each takes, and how large the picture gets to be. */
    private fun dragging(view: (DrawingSession, Int, Int) -> Unit) {
        for (lights in listOf(1, 3)) {
            val d = Desk(view, 2000, 1500)
            d.s.addSceneObject(Shape3D.Figure); d.s.setSceneEditing(true); d.run()
            if (lights == 3) { d.s.addSceneLight(LightType.Spot); d.s.addSceneLight(LightType.Point); d.s.selectSceneObject(0); d.run() }
            val h = d.handle(HandleKind.Part, Grab.HandR.ordinal)
            d.s.scene3dOverlay()
            d.down(h.x, h.y)
            val times = ArrayList<Float>()
            var solve = 0f
            for (k in 1..90) {
                val a = k * 0.07
                val t = SystemClock.elapsedRealtimeNanos()
                d.move(h.x - 120f * (1 - kotlin.math.cos(a)).toFloat(), h.y - 260f * kotlin.math.sin(a * 0.5).toFloat())
                val m = SystemClock.elapsedRealtimeNanos()
                d.s.scene3dOverlay()
                val e = SystemClock.elapsedRealtimeNanos()
                // (The size settles first.)
                if (k > 30) { times.add((e - t) / 1e6f); solve += (m - t) / 1e6f }
            }
            d.up()
            times.sort()
            out.append("scene3d drag, $lights light${if (lights > 1) "s" else ""}: a frame takes %.1f ms, the slowest tenth %.1f ms (posing itself %.1f ms), drawn at ${d.s.sceneSpeed().second} px\n".format(times[times.size / 2], times[times.size * 9 / 10], solve / times.size))
        }
    }

    /** Pictures for a look, and how long they take. */
    private fun look(dir: File) {
        val base = Scene3D(yaw = 22f, pitch = 5f, distance = 4.6f, targetY = 0.9f, visible = true)
        save(dir, "figures", Scene3DRenderer.render(base.copy(objects = listOf(
            Scene3D.create(Shape3D.Figure, -0.9f, 0f), Scene3D.create(Shape3D.Figure, -0.1f, 0f, FigureBody.Female),
            Scene3D.create(Shape3D.Figure, 0.9f, 0f).copy(turn = -30f, pose = Poses.named("Walk")))), 1500, 1100))
        val one = base.copy(objects = listOf(Scene3D.create(Shape3D.Figure)))
        val many = one.copy(objects = one.objects + Scene3D.create(Shape3D.Sphere, 1f, 0.5f) + Scene3D.create(Shape3D.Figure, -1f, 0f, FigureBody.Female),
            lights = listOf(LightType.Sun, LightType.Spot, LightType.Area).map { Light3D.create(it) })
        fun time(s: Scene3D, w: Int, h: Int, fine: Boolean): Long {
            // A little bent each time, as when posing: the figure is made anew.
            fun bent(k: Int) = s.copy(objects = s.objects.mapIndexed { i, o -> if (i == 0) o.copy(pose = Poses.named("Walk").also { it[Joint.ElbowL.at] += k }) else o })
            val kept = Scene3DRenderer.Buffers()
            val b = Scene3DRenderer.render(bent(0), w, h, fine = fine, buffers = kept)
            repeat(3) { Scene3DRenderer.render(bent(it), w, h, fine = fine, reuse = b, buffers = kept) }
            val t = SystemClock.elapsedRealtimeNanos()
            repeat(5) { Scene3DRenderer.render(bent(it + 5), w, h, fine = fine, reuse = b, buffers = kept) }
            return (SystemClock.elapsedRealtimeNanos() - t) / 5_000_000
        }
        out.append("scene3d speed: posing at 900 px, one sun ${time(one, 900, 675, false)} ms, two figures and three lights ${time(many, 900, 675, false)} ms; " +
            "at rest at 1900 px ${time(one, 1900, 1425, true)} ms and ${time(many, 1900, 1425, true)} ms\n")
    }
}
