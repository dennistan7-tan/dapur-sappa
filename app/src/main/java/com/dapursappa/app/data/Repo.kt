package com.dapursappa.app.data

import java.time.LocalDate

/** Semua perubahan data lewat sini supaya otomatis tercatat di Riwayat. */
object Repo {
    fun log(me: Me, cat: String, title: String, detail: String) {
        Store.put(Audit(Store.newId(), System.currentTimeMillis(), if (me.isDev) "Developer" else me.name, cat, title, detail).toJson())
    }

    fun savePurchase(p: Purchase, old: Purchase?, me: Me) {
        Store.put(p.toJson())
        if (old == null) {
            log(me, "Belanja", "Tambah belanja: ${p.name}", purchaseLine(p))
        } else {
            val ch = ArrayList<String>()
            if (old.name != p.name) ch.add("Nama ${old.name} → ${p.name}")
            if (old.price != p.price) ch.add("Harga ${Fmt.rp(old.price)} → ${Fmt.rp(p.price)}")
            if (old.qty != p.qty || old.unit != p.unit) ch.add("Jumlah ${Fmt.num(old.qty)} ${old.unit} → ${Fmt.num(p.qty)} ${p.unit}")
            if (old.kind != p.kind) ch.add("Jenis ${old.kind.label} → ${p.kind.label}")
            if (old.useDate != p.useDate) ch.add("Untuk tanggal ${old.useDate} → ${p.useDate}")
            if (old.daily != p.daily) ch.add(if (p.daily) "Kemasan jadi spesial harian" else "Kemasan jadi stok bulanan")
            if (ch.isNotEmpty()) log(me, "Belanja", "Edit belanja: ${p.name}", ch.joinToString("\n"))
        }
    }

    fun deletePurchase(p: Purchase, me: Me) {
        Store.put(p.copy(deleted = true).toJson())
        log(me, "Belanja", "Hapus belanja: ${p.name}", purchaseLine(p) + " · Dihapus")
    }

    private fun purchaseLine(p: Purchase) =
        "${Fmt.num(p.qty)} ${p.unit} · ${Fmt.rp(p.price)} · ${p.kind.label}${if (p.daily) " (spesial harian)" else ""}".replace("  ", " ")

    fun saveOrder(o: Order, old: Order?, me: Me) {
        Store.put(o.toJson())
        if (old == null) {
            log(me, "Order", "Tambah order ${o.customer}", orderLine(o))
        } else {
            val ch = ArrayList<String>()
            if (old.customer != o.customer) ch.add("Nama ${old.customer} → ${o.customer}")
            if (old.location != o.location) ch.add("Lokasi ${old.location} → ${o.location}")
            if (old.pax != o.pax) ch.add("Pax ${old.pax} → ${o.pax}")
            if (old.portionPrice != o.portionPrice) ch.add("Harga porsi ${Fmt.rp(old.portionPrice)} → ${Fmt.rp(o.portionPrice)}")
            if (old.shipping != o.shipping) ch.add("Charge ongkir ${Fmt.rp(old.shipping)} → ${Fmt.rp(o.shipping)}")
            if (old.extrasTotal != o.extrasTotal) ch.add("Tambahan ${Fmt.rp(old.extrasTotal)} → ${Fmt.rp(o.extrasTotal)}")
            if (old.paid != o.paid) ch.add(if (o.paid) "Belum bayar → Lunas" else "Lunas → Belum bayar")
            if (old.onlyExtra != o.onlyExtra) ch.add(if (o.onlyExtra) "Jadi lauk saja" else "Jadi porsi")
            if (old.date != o.date) ch.add("Tanggal ${old.date} → ${o.date}")
            if (old.remarks != o.remarks) ch.add("Remarks diubah")
            if (old.delivery != o.delivery) ch.add("Waktu antar ${old.delivery.ifBlank { "-" }} → ${o.delivery.ifBlank { "-" }}")
            if (ch.isNotEmpty()) log(me, "Order", "Edit order ${o.customer}", ch.joinToString("\n"))
        }
    }

    /** Simpan beberapa order sekaligus (satu customer, beberapa hari). */
    fun saveOrders(list: List<Order>, me: Me) {
        if (list.isEmpty()) return
        list.forEach { Store.put(it.toJson()) }
        val f = list.first()
        val dl = if (f.delivery.isNotBlank()) " · " + f.delivery else ""
        if (list.size == 1) {
            log(me, "Order", "Tambah order ${f.customer}", orderLine(f) + dl)
        } else {
            val days = list.joinToString(", ") { Fmt.dayName(LocalDate.parse(it.date)) + " " + Fmt.dayMon(LocalDate.parse(it.date)) }
            log(me, "Order", "Tambah order ${f.customer} · ${list.size} hari", days + "\n" + orderLine(f) + " per hari" + dl)
        }
    }

    /** Tandai lunas / batal lunas beberapa order sekaligus (satu customer, satu minggu). */
    fun markPaid(list: List<Order>, paid: Boolean, method: String, me: Me) {
        if (list.isEmpty()) return
        list.forEach { Store.put(it.copy(paid = paid, payMethod = if (paid) method else "").toJson()) }
        val f = list.first()
        if (!paid) {
            val key = f.customer.trim().lowercase()
            val mon = Fmt.mondayOf(LocalDate.parse(f.date)).toString()
            Store.put(Settlement(Settlement.idOf(key, mon), key, f.customer.trim(), mon, "", "", System.currentTimeMillis(), "", emptyList(), true).toJson())
        }
        val wk = Fmt.weekNo(LocalDate.parse(f.date))
        if (paid) log(me, "Order", "Lunas ${f.customer} · Week $wk", "${list.size} order · ${Fmt.rp(list.sumOf { it.total })} · via $method")
        else log(me, "Order", "Batal lunas ${f.customer} · Week $wk", "${list.size} order kembali Belum bayar")
    }

    /** Konfirmasi pelunasan satu customer satu minggu; juga dipakai untuk mengubah pelunasan yang sudah ada. */
    fun submitSettlement(c: ConfCust, method: String, note: String, incomes: List<Income>, me: Me) {
        val a = c.week.toString()
        val id = Settlement.idOf(c.key, a)
        val old = c.settlement
        val inc = incomes.filter { it.amount > 0 }
        val who = if (me.isDev) "Developer" else me.name
        Store.put(Settlement(id, c.key, c.name, a, method, note.trim(), System.currentTimeMillis(), who, inc).toJson())
        c.orders.forEach { Store.put(it.copy(paid = true, payMethod = method).toJson()) }
        val wk = Fmt.weekNo(c.week)
        val ex = if (inc.isNotEmpty()) " · Tambahan ${Fmt.rp(inc.sumOf { it.amount })} (" + inc.joinToString(", ") { it.reason } + ")" else ""
        val nt = if (note.isNotBlank()) "\nCatatan: ${note.trim()}" else ""
        log(me, "Order", (if (old == null) "Pelunasan " else "Ubah pelunasan ") + "${c.name} · Week $wk",
            "${Fmt.rp(c.bill)} · via $method$ex$nt")
    }

    fun cancelSettlement(c: ConfCust, me: Me) {
        val a = c.week.toString()
        c.settlement?.let { Store.put(it.copy(deleted = true).toJson()) }
        c.orders.forEach { Store.put(it.copy(paid = false, payMethod = "").toJson()) }
        log(me, "Order", "Batal pelunasan ${c.name} · Week ${Fmt.weekNo(c.week)}", "${c.orders.size} order kembali Belum bayar")
    }

    /** Ubah pemakaian kemasan bulanan di satu hari. qty null = kembali otomatis (= jumlah pax). */
    fun setKemasanUse(date: String, name: String, qty: Int?, pax: Int, me: Me) {
        val id = KemasanUse.idOf(date, name)
        Store.put(KemasanUse(id, date, name, qty ?: 0, qty == null).toJson())
        log(me, "Belanja", "Ubah pemakaian kemasan: $name", if (qty == null) "$date · kembali otomatis ($pax pcs)" else "$date · $qty pcs (dari $pax pax)")
    }

    fun deleteOrder(o: Order, me: Me) {
        Store.put(o.copy(deleted = true).toJson())
        log(me, "Order", "Hapus order ${o.customer}", orderLine(o) + " · Dihapus")
    }

    private fun orderLine(o: Order) =
        (if (o.onlyExtra) "Lauk saja" else "${o.pax} pax") + " · " + Fmt.rp(o.total) + " · " + (if (o.paid) "Lunas" else "Belum bayar")

    fun saveExpense(e: Expense, me: Me) {
        Store.put(e.toJson())
        log(me, "Pengeluaran", "Tambah pengeluaran: ${e.name}", "${Fmt.rp(e.amount)} · " + (if (e.monthly) "Profit Bulanan" else "Profit Harian"))
    }

    fun deleteExpense(e: Expense, me: Me) {
        Store.put(e.copy(deleted = true).toJson())
        log(me, "Pengeluaran", "Hapus pengeluaran: ${e.name}", "${Fmt.rp(e.amount)} · Dihapus")
    }

    fun saveMenu(newM: Menu, old: Menu?, me: Me) {
        Store.put(newM.toJson())
        val base = old ?: Menu.empty(newM.week)
        val monday = LocalDate.parse(newM.week)
        val ch = ArrayList<String>()
        for (i in 0 until 7) {
            val dn = Fmt.dayName(monday.plusDays(i.toLong()))
            if (base.days[i] != newM.days[i]) {
                ch.add("$dn: ${base.days[i].replace("\n", " / ").ifBlank { "Belum diisi" }} → ${newM.days[i].replace("\n", " / ").ifBlank { "Belum diisi" }}")
            }
            if (base.libur[i] != newM.libur[i]) ch.add("$dn: " + (if (newM.libur[i]) "Libur" else "Buka"))
        }
        if (base.price != newM.price) ch.add("Harga porsi ${Fmt.rp(base.price)} → ${Fmt.rp(newM.price)}")
        if (ch.isNotEmpty()) log(me, "Menu", "Ubah menu Week ${Fmt.weekNo(monday)}", ch.joinToString("\n"))
    }

    fun saveUsers(users: List<UserCfg>, me: Me) {
        Store.put(usersToJson(users))
        log(me, "User", "Ubah nama user", users.joinToString(", ") { it.name })
    }
}
