package app.monoplay.data

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** Fertig sortierte Playlist in einem kompakten Format. Öffnet um ein Vielfaches schneller als das JSON des Anbieters. */
object LibraryCache {
    private const val VERSION = 1

    fun write(f: File, l: Library) {
        val tmp = File(f.path + ".tmp")
        try {
            DataOutputStream(tmp.outputStream().buffered(128 * 1024)).use { o ->
                o.writeInt(VERSION)
                o.writeUTF(l.epgUrl)
                l.account.let { o.writeUTF(it.status); o.writeLong(it.expires); o.writeUTF(it.maxConnections); o.writeUTF(it.timezone) }
                listOf(l.liveCategories, l.movieCategories, l.seriesCategories).forEach { c -> o.list(c) { writeUTF(it.id); writeUTF(it.name) } }
                o.list(l.channels) { c ->
                    base(c); text(c.source); writeUTF(c.epgId); writeInt(c.number); writeInt(c.archiveDays); writeUTF(c.userAgent); text(c.referer)
                }
                o.list(l.movies) { m -> base(m); text(m.source); writeUTF(m.rating); writeLong(m.added) }
                o.list(l.series) { s ->
                    base(s); writeUTF(s.remoteId); text(s.plot); writeUTF(s.genre); writeUTF(s.rating); writeUTF(s.year); text(s.backdrop); writeLong(s.added)
                    list(s.episodes) { e ->
                        writeUTF(e.key); text(e.title); writeInt(e.season); writeInt(e.number); text(e.source); text(e.image); text(e.plot); writeUTF(e.duration)
                    }
                }
            }
            f.delete()
            tmp.renameTo(f)
        } finally {
            tmp.delete()
        }
    }

    fun read(f: File): Library? {
        if (!f.exists()) return null
        return try {
            DataInputStream(f.inputStream().buffered(128 * 1024)).use { i ->
                if (i.readInt() != VERSION) return null
                val epg = i.readUTF()
                val acc = AccountInfo(i.readUTF(), i.readLong(), i.readUTF(), i.readUTF())
                val cats = List(3) { i.list { Category(readUTF(), readUTF()) } }
                // Kategorien wiederholen sich bei jedem Eintrag: denselben Text wiederverwenden.
                val ids = HashMap<String, String>()
                fun id() = i.readUTF().let { t -> ids.getOrPut(t) { t } }
                val channels = i.list { Channel(readUTF(), text(), text(), id(), text(), readUTF(), readInt(), readInt(), readUTF(), text()) }
                val movies = i.list { Movie(readUTF(), text(), text(), id(), text(), id(), readLong()) }
                val series = i.list {
                    Series(
                        readUTF(), text(), text(), id(), readUTF(), text(), id(), id(), id(), text(), readLong(),
                        list { Episode(readUTF(), text(), readInt(), readInt(), text(), text(), text(), readUTF()) },
                    )
                }
                Library(cats[0], channels, cats[1], movies, cats[2], series, epg, acc)
            }
        } catch (e: Exception) {
            f.delete()
            null
        }
    }

    private fun DataOutputStream.base(m: MediaItemInfo) { writeUTF(m.key); text(m.name); text(m.image); writeUTF(m.categoryId) }

    /** writeUTF kann höchstens 64 KB, deshalb überlange Texte kürzen statt abzubrechen. */
    private fun DataOutputStream.text(s: String) = writeUTF(if (s.length > 20_000) s.take(20_000) else s)
    private fun DataInputStream.text(): String = readUTF()
    private inline fun <T> DataOutputStream.list(l: List<T>, each: DataOutputStream.(T) -> Unit) { writeInt(l.size); l.forEach { each(it) } }
    private inline fun <T> DataInputStream.list(each: DataInputStream.() -> T): List<T> {
        val n = readInt()
        if (n == 0) return emptyList()
        val out = ArrayList<T>(n)
        repeat(n) { out += each() }
        return out
    }
}
