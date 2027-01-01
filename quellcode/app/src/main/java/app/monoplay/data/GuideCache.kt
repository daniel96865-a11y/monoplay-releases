package app.monoplay.data

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.IdentityHashMap

/** Speichert das fertig verglichene Programm, damit es beim nächsten Start sofort da ist. */
object GuideCache {
    private const val VERSION = 1

    class Saved(val guide: Guide, val signature: String, val time: Long)

    fun write(f: File, guide: Guide, signature: String) {
        val tmp = File(f.path + ".tmp")
        try {
            DataOutputStream(tmp.outputStream().buffered(64 * 1024)).use { o ->
                o.writeInt(VERSION); o.writeUTF(signature); o.writeLong(System.currentTimeMillis())
                o.strings(guide.countries); o.strings(guide.problems)
                val refs = HashMap<String, Int>()
                o.writeInt(guide.publicChannels.size)
                guide.publicChannels.forEachIndexed { i, c -> refs[c.ref] = i; o.channel(c) }
                // HD- und SD-Fassungen teilen sich ein Programm und werden nur einmal geschrieben.
                val all = guide.entries
                val index = IdentityHashMap<ChannelEpg, Int>()
                val list = ArrayList<ChannelEpg>()
                all.values.forEach { e -> if (e !in index) { index[e] = list.size; list += e } }
                o.writeInt(list.size)
                list.forEach { e ->
                    o.writeByte(e.status.ordinal); o.writeInt(e.shiftMinutes)
                    o.writeInt(e.match?.let { refs[it.ref] } ?: -1)
                    o.writeInt(e.programs.size)
                    e.programs.forEach { p -> o.writeLong(p.start); o.writeLong(p.end); o.writeUTF(p.title); o.writeUTF(p.desc) }
                }
                o.writeInt(all.size)
                all.forEach { (k, e) -> o.writeUTF(k); o.writeInt(index.getValue(e)) }
            }
            f.delete()
            tmp.renameTo(f)
        } finally {
            tmp.delete()
        }
    }

    fun read(f: File): Saved? {
        if (!f.exists()) return null
        return try {
            DataInputStream(f.inputStream().buffered(64 * 1024)).use { i ->
                if (i.readInt() != VERSION) return null
                val signature = i.readUTF()
                val time = i.readLong()
                val countries = i.strings()
                val problems = i.strings()
                val channels = List(i.readInt()) { EpgChannel(i.readUTF(), i.readUTF(), i.readUTF(), i.strings()) }
                val list = List(i.readInt()) {
                    val status = EpgStatus.entries[i.readByte().toInt()]
                    val shift = i.readInt()
                    val match = channels.getOrNull(i.readInt())
                    ChannelEpg(List(i.readInt()) { Program(i.readLong(), i.readLong(), i.readUTF(), i.readUTF()) }, status, match, shift)
                }
                val n = i.readInt()
                val map = HashMap<String, ChannelEpg>(n * 2)
                repeat(n) { map[i.readUTF()] = list[i.readInt()] }
                Saved(Guide(map, channels, countries, problems), signature, time)
            }
        } catch (e: Exception) {
            f.delete()
            null
        }
    }

    private fun DataOutputStream.strings(l: List<String>) { writeInt(l.size); l.forEach { writeUTF(it) } }
    private fun DataInputStream.strings(): List<String> = List(readInt()) { readUTF() }
    private fun DataOutputStream.channel(c: EpgChannel) { writeUTF(c.source); writeUTF(c.country); writeUTF(c.id); strings(c.names) }
}
