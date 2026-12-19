package com.arrowy.solver

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

class Arrow(val path: MutableList<IntArray>, val bad: Boolean = false) {
    var n = 0
    var dir = intArrayOf(0, 0)
}

class Res(val arrows: List<Arrow>, val nx: Int, val ny: Int, val s: Double, val x0: Double, val y0: Double)

class Lat(
    val s: Double, val x0: Double, val y0: Double, val nx: Int, val ny: Int,
    val bx1: Int, val bx2: Int, val by1: Int, val by2: Int
)

object Solver {

    @Volatile private var locked: Lat? = null
    private var lastBox = intArrayOf(0, 0, 0, 0)

    fun unlock() { locked = null }

    /** Pehle locked grid try karta hai, nahi chale to naye sire se andaza lagata hai aur lock karta hai. */
    fun analyze(px: IntArray, W: Int, H: Int): Res? {
        val lk = locked
        if (lk != null) {
            val r = analyzeWith(px, W, H, lk)
            if (r != null && r.arrows.isNotEmpty() && r.arrows.none { it.bad }) return r
            locked = null
        }
        val r = analyzeWith(px, W, H, null)
        if (r != null && r.arrows.isNotEmpty() && r.arrows.none { it.bad }) {
            locked = Lat(r.s, r.x0, r.y0, r.nx, r.ny, lastBox[0], lastBox[1], lastBox[2], lastBox[3])
        }
        return r
    }

    private fun analyzeWith(px: IntArray, W: Int, H: Int, lk: Lat?): Res? {
        val total = W * H
        val dark = BooleanArray(total)
        val white = BooleanArray(total)
        val bg = BooleanArray(total)
        for (i in 0 until total) {
            val p = px[i]
            val r = (p shr 16) and 255
            val g = (p shr 8) and 255
            val b = p and 255
            dark[i] = r < 130 && g < 130 && b < 175
            white[i] = r >= 252 && g >= 252 && b >= 252
            bg[i] = abs(r - 247) <= 4 && abs(g - 248) <= 4 && abs(b - 251) <= 5
        }
        // ---- board box ----
        val cc = IntArray(W)
        for (y in 0 until H) for (x in 0 until W) if (white[y * W + x]) cc[x]++
        var mc = 0
        for (x in 0 until W) if (cc[x] > mc) mc = cc[x]
        if (mc < H / 4) return null
        var bx1 = 0
        var bx2 = W - 1
        for (x in 0 until W) if (cc[x] > 0.5 * mc) { bx1 = x; break }
        for (x in W - 1 downTo 0) if (cc[x] > 0.5 * mc) { bx2 = x; break }
        var by1 = 0
        var by2 = H - 1
        var best = 0
        var rs = -1
        var last = -1
        fun endRun() {
            if (rs >= 0 && last - rs + 1 > best) { best = last - rs + 1; by1 = rs; by2 = last }
            rs = -1
        }
        for (y in 0 until H) {
            var n = 0
            for (x in bx1..bx2) if (bg[y * W + x]) n++
            if (n < 0.5 * (bx2 - bx1 + 1)) {
                if (rs < 0) rs = y
                last = y
            } else if (rs >= 0 && y - last > 20) endRun()
        }
        endRun()
        if (best < H * 0.2) return null
        val ins = ((bx2 - bx1) * 0.02).roundToInt()
        bx1 += ins; bx2 -= ins; by1 += ins; by2 -= ins
        lastBox = intArrayOf(bx1, bx2, by1, by2)
        var S: Double
        var X0: Double
        var Y0: Double
        var nx: Int
        var ny: Int
        if (lk != null) {
            if (abs(lk.bx1 - bx1) > 6 || abs(lk.bx2 - bx2) > 6 || abs(lk.by1 - by1) > 6 || abs(lk.by2 - by2) > 6) return null
            S = lk.s; X0 = lk.x0; Y0 = lk.y0; nx = lk.nx; ny = lk.ny
        } else {
            val bw = bx2 - bx1 + 1
            val rawX = DoubleArray(W)
            val rawY = DoubleArray(H)
            for (y in by1..by2) for (x in bx1..bx2) if (dark[y * W + x]) { rawX[x]++; rawY[y]++ }
            fun smooth(a: DoubleArray): DoubleArray {
                val o = DoubleArray(a.size)
                for (i in 2 until a.size - 2) o[i] = a[i - 2] + a[i - 1] + a[i] + a[i + 1] + a[i + 2]
                return o
            }
            val PX = smooth(rawX)
            val PY = smooth(rawY)
            fun at(P: DoubleArray, v: Double): Double {
                val i = v.roundToInt()
                return if (i in P.indices) P[i] else 0.0
            }
            fun contrast(P: DoubleArray, lo: Int, hi: Int, s: Double, o: Double): Double {
                var a = 0.0; var na = 0; var m = 0.0; var nm = 0
                var v = lo + o
                while (v <= hi) {
                    a += at(P, v); na++
                    val w = v + s / 2
                    if (w <= hi) { m += at(P, w); nm++ }
                    v += s
                }
                return if (na > 2) a / na - (if (nm > 0) m / nm else 0.0) else -1e9
            }
            fun bestOff(P: DoubleArray, lo: Int, hi: Int, s: Double, step: Double): DoubleArray {
                var bo = 0.0
                var bsc = -1e18
                var o = 0.0
                while (o < s) {
                    val c = contrast(P, lo, hi, s, o)
                    if (c > bsc) { bsc = c; bo = o }
                    o += step
                }
                return doubleArrayOf(bo, bsc)
            }
            val sMin = max(20.0, bw * 0.05)
            val sMax = bw * 0.16
            val cand = ArrayList<DoubleArray>()
            var top = -1e18
            var s = sMin
            while (s <= sMax) {
                val sc = bestOff(PX, bx1, bx2, s, 1.0)[1] + bestOff(PY, by1, by2, s, 1.0)[1]
                cand.add(doubleArrayOf(s, sc))
                if (sc > top) top = sc
                s += 0.5
            }
            val bs = cand.firstOrNull { it[1] >= 0.7 * top }?.get(0) ?: return null
            S = bs
            var ox = 0.0
            var oy = 0.0
            var fb = -1e18
            var t = bs - 1
            while (t <= bs + 1) {
                val a = bestOff(PX, bx1, bx2, t, 0.25)
                val b = bestOff(PY, by1, by2, t, 0.25)
                if (a[1] + b[1] > fb) { fb = a[1] + b[1]; S = t; ox = a[0]; oy = b[0] }
                t += 0.1
            }
            X0 = bx1 + ox
            Y0 = by1 + oy
            nx = floor((bx2 - X0) / S).toInt() + 1
            ny = floor((by2 - Y0) / S).toInt() + 1
            for (pass in 0 until 1) {
                val f = refineWithDots(px, dark, W, H, S, X0, Y0, bx1, bx2, by1, by2) ?: break
                S = f[0]; X0 = f[1]; Y0 = f[2]
                nx = floor((bx2 - X0) / S).toInt() + 1
                ny = floor((by2 - Y0) / S).toInt() + 1
            }
        }
        if (nx < 3 || ny < 3 || nx > 40 || ny > 60) return null
        fun NX(i: Int) = X0 + i * S
        fun NY(j: Int) = Y0 + j * S
        fun isD(x: Double, y: Double): Boolean {
            val xi = x.roundToInt()
            val yi = y.roundToInt()
            return xi in 0 until W && yi in 0 until H && dark[yi * W + xi]
        }
        val tol = max(2, (S * 0.05).roundToInt())
        fun edge(i1: Int, j1: Int, i2: Int, j2: Int): Boolean {
            val ax = NX(i1); val ay = NY(j1); val bx = NX(i2); val by = NY(j2)
            val L = hypot(bx - ax, by - ay)
            val ux = (bx - ax) / L; val uy = (by - ay) / L
            val vx = -uy; val vy = ux
            var n = 0
            var k = 0
            var d = 0.22 * L
            while (d <= 0.78 * L) {
                val x = ax + ux * d
                val y = ay + uy * d
                n++
                var hit = false
                var o = -tol
                while (o <= tol && !hit) {
                    if (isD(x + vx * o, y + vy * o)) hit = true
                    o++
                }
                if (hit) k++
                d += 2.0
            }
            return n > 0 && k >= 0.96 * n
        }
        // ---- graph ----
        fun id(i: Int, j: Int) = j * nx + i
        val adj = Array(nx * ny) { ArrayList<Int>() }
        for (j in 0 until ny) for (i in 0 until nx) {
            if (i + 1 < nx && edge(i, j, i + 1, j)) { adj[id(i, j)].add(id(i + 1, j)); adj[id(i + 1, j)].add(id(i, j)) }
            if (j + 1 < ny && edge(i, j, i, j + 1)) { adj[id(i, j)].add(id(i, j + 1)); adj[id(i, j + 1)].add(id(i, j)) }
        }
        fun widthAt(i: Int, j: Int, di: Int, dj: Int): Int {
            var mx = 0
            val cx = NX(i); val cy = NY(j)
            val vx = -dj; val vy = di
            val half = S * 0.45
            var b = -S * 0.4
            while (b <= S * 0.4) {
                val x = cx + di * b
                val y = cy + dj * b
                var w = 0
                var o = -half
                while (o <= half) {
                    if (isD(x + vx * o, y + vy * o)) w++
                    o += 1.0
                }
                if (w > mx) mx = w
                b += 1.5
            }
            return mx
        }
        val seen = BooleanArray(nx * ny)
        val arrows = ArrayList<Arrow>()
        for (n0 in 0 until nx * ny) {
            if (seen[n0] || adj[n0].isEmpty()) continue
            val comp = ArrayList<Int>()
            val st = ArrayList<Int>()
            st.add(n0); seen[n0] = true
            while (st.isNotEmpty()) {
                val c = st.removeAt(st.size - 1)
                comp.add(c)
                for (m in adj[c]) if (!seen[m]) { seen[m] = true; st.add(m) }
            }
            val ends = comp.filter { adj[it].size == 1 }
            if (ends.size != 2 || comp.any { adj[it].size > 2 }) {
                arrows.add(Arrow(comp.map { intArrayOf(it % nx, it / nx) }.toMutableList(), true))
                continue
            }
            val path = ArrayList<Int>()
            path.add(ends[0])
            var prev = -1
            var cur = ends[0]
            while (true) {
                val nxt = adj[cur].firstOrNull { it != prev } ?: break
                path.add(nxt); prev = cur; cur = nxt
            }
            val P = path.map { intArrayOf(it % nx, it / nx) }.toMutableList()
            val a0 = P[0]; val a1 = P[1]
            val b0 = P[P.size - 1]; val b1 = P[P.size - 2]
            val dA = intArrayOf(sign((a0[0] - a1[0]).toDouble()).toInt(), sign((a0[1] - a1[1]).toDouble()).toInt())
            val dB = intArrayOf(sign((b0[0] - b1[0]).toDouble()).toInt(), sign((b0[1] - b1[1]).toDouble()).toInt())
            val wA = widthAt(a0[0], a0[1], dA[0], dA[1])
            val wB = widthAt(b0[0], b0[1], dB[0], dB[1])
            if (wA > wB) P.reverse()
            arrows.add(Arrow(P))
        }
        return Res(arrows, nx, ny, S, X0, Y0)
    }

    /** Board ke saare dots (khali nodes) dhundhkar grid (spacing, x0, y0) ko pakka karta hai. Kam dots hon to null. */
    private fun refineWithDots(
        px: IntArray, dark: BooleanArray, W: Int, H: Int,
        S: Double, X0: Double, Y0: Double,
        bx1: Int, bx2: Int, by1: Int, by2: Int
    ): DoubleArray? {
        val dx = ArrayList<Double>()
        val dy = ArrayList<Double>()
        val seenD = BooleanArray(W * H)
        val stack = IntArray(W * H)
        fun isDot(idx: Int): Boolean {
            val p = px[idx]
            val r = (p shr 16) and 255
            val g = (p shr 8) and 255
            val b = p and 255
            return abs(r - 213) <= 7 && abs(g - 219) <= 7 && abs(b - 238) <= 7
        }
        for (y in by1..by2) for (x in bx1..bx2) {
            val i0 = y * W + x
            if (seenD[i0] || !isDot(i0)) continue
            var sp = 0
            stack[sp++] = i0
            seenD[i0] = true
            var cnt = 0
            var sx = 0.0; var sy = 0.0
            var minX = x; var maxX = x; var minY = y; var maxY = y
            while (sp > 0) {
                val c = stack[--sp]
                val cy = c / W
                val cx = c % W
                cnt++; sx += cx; sy += cy
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy
                if (cx > 0 && !seenD[c - 1] && isDot(c - 1)) { seenD[c - 1] = true; stack[sp++] = c - 1 }
                if (cx < W - 1 && !seenD[c + 1] && isDot(c + 1)) { seenD[c + 1] = true; stack[sp++] = c + 1 }
                if (cy > 0 && !seenD[c - W] && isDot(c - W)) { seenD[c - W] = true; stack[sp++] = c - W }
                if (cy < H - 1 && !seenD[c + W] && isDot(c + W)) { seenD[c + W] = true; stack[sp++] = c + W }
            }
            val w = maxX - minX + 1
            val h = maxY - minY + 1
            if (cnt < 14 || cnt > 120 || w < 3 || h < 3 || w > 14 || h > 14 || abs(w - h) > 3) continue
            val mx = sx / cnt
            val my = sy / cnt
            // aas-paas koi dark pixel na ho
            var near = false
            var yy = my.roundToInt() - 9
            while (yy <= my.roundToInt() + 9 && !near) {
                var xx = mx.roundToInt() - 9
                while (xx <= mx.roundToInt() + 9) {
                    if (xx in 0 until W && yy in 0 until H && dark[yy * W + xx]) { near = true; break }
                    xx++
                }
                yy++
            }
            if (near) continue
            dx.add(mx); dy.add(my)
        }
        if (dx.size < 6) return null
        var s = S
        var x0 = X0
        var y0 = Y0
        for (pass in 0 until 3) {
            val ii = ArrayList<Int>(); val jj = ArrayList<Int>()
            val cx = ArrayList<Double>(); val cy = ArrayList<Double>()
            for (k in dx.indices) {
                val fi = (dx[k] - x0) / s
                val fj = (dy[k] - y0) / s
                val i = fi.roundToInt()
                val j = fj.roundToInt()
                if (abs(fi - i) > 0.3 || abs(fj - j) > 0.3) continue
                ii.add(i); jj.add(j); cx.add(dx[k]); cy.add(dy[k])
            }
            if (ii.size < 6) return null
            var keep = BooleanArray(ii.size) { true }
            var fit: DoubleArray? = null
            for (round in 0 until 2) {
                var n = 0
                var mi = 0.0; var mj = 0.0; var mx = 0.0; var my = 0.0
                for (k in ii.indices) if (keep[k]) { n++; mi += ii[k]; mj += jj[k]; mx += cx[k]; my += cy[k] }
                if (n < 6) return null
                mi /= n; mj /= n; mx /= n; my /= n
                var sxx = 0.0; var sxy = 0.0
                for (k in ii.indices) if (keep[k]) {
                    sxx += (ii[k] - mi) * (ii[k] - mi) + (jj[k] - mj) * (jj[k] - mj)
                    sxy += (ii[k] - mi) * (cx[k] - mx) + (jj[k] - mj) * (cy[k] - my)
                }
                if (sxx < 4.0) return null
                val ns = sxy / sxx
                val nx0 = mx - mi * ns
                val ny0 = my - mj * ns
                var worst = 0.0
                val nk = BooleanArray(ii.size)
                for (k in ii.indices) {
                    val e = max(abs(nx0 + ii[k] * ns - cx[k]), abs(ny0 + jj[k] * ns - cy[k]))
                    nk[k] = keep[k] && e <= 2.5
                    if (keep[k] && e > worst) worst = e
                }
                fit = doubleArrayOf(ns, nx0, ny0)
                if (worst <= 2.5) break
                keep = nk
            }
            val f = fit ?: return null
            if (abs(f[0] - S) > 0.08 * S) return null
            s = f[0]; x0 = f[1]; y0 = f[2]
        }
        return doubleArrayOf(s, x0, y0)
    }

    /** Wo arrows jo abhi bina kisi aur arrow ke roke nikal sakte hain (bad arrows ko rukawat maana jata hai). */
    fun free(arrows: List<Arrow>, nx: Int, ny: Int): List<Arrow> {
        val occ = HashMap<Int, Arrow>()
        for (a in arrows) for (p in a.path) occ[p[1] * nx + p[0]] = a
        val out = ArrayList<Arrow>()
        for (a in arrows) {
            if (a.bad || a.path.size < 2) continue
            val h = a.path[a.path.size - 1]
            val q = a.path[a.path.size - 2]
            val dx = sign((h[0] - q[0]).toDouble()).toInt()
            val dy = sign((h[1] - q[1]).toDouble()).toInt()
            var x = h[0] + dx
            var y = h[1] + dy
            var ok = true
            while (x in 0 until nx && y in 0 until ny) {
                val o = occ[y * nx + x]
                if (o != null && o !== a) { ok = false; break }
                x += dx; y += dy
            }
            if (ok) out.add(a)
        }
        return out
    }

    /** Returns how many arrows could be ordered. Sets Arrow.n (1..) for solvable ones. */
    fun solve(arrows: List<Arrow>, nx: Int, ny: Int): Int {
        val ok = arrows.filter { !it.bad }
        for (a in ok) {
            a.n = 0
            val h = a.path[a.path.size - 1]
            val q = a.path[a.path.size - 2]
            a.dir = intArrayOf(sign((h[0] - q[0]).toDouble()).toInt(), sign((h[1] - q[1]).toDouble()).toInt())
        }
        val occ = HashMap<Int, Int>()
        ok.forEachIndexed { k, a -> for (p in a.path) occ[p[1] * nx + p[0]] = k }
        val alive = HashSet<Int>()
        for (k in ok.indices) alive.add(k)
        var n = 0
        var moved = true
        while (alive.isNotEmpty() && moved) {
            moved = false
            for (k in alive.toList()) {
                val a = ok[k]
                val h = a.path[a.path.size - 1]
                var x = h[0] + a.dir[0]
                var y = h[1] + a.dir[1]
                var free = true
                while (x in 0 until nx && y in 0 until ny) {
                    val o = occ[y * nx + x]
                    if (o != null && o != k && alive.contains(o)) { free = false; break }
                    x += a.dir[0]; y += a.dir[1]
                }
                if (free) { n++; a.n = n; alive.remove(k); moved = true }
            }
        }
        return n
    }
}
