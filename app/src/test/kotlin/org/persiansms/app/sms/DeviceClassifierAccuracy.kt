package org.persiansms.app.sms

import android.database.sqlite.SQLiteDatabase
import android.os.Process
import org.persiansms.app.sms.classification.OfflineMessageClassifier

object DeviceClassifierAccuracy {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.contentEquals(arrayOf("feedback"))) {
            feedback()
            return
        }
        check(args.isEmpty() && Process.myUid() == 2000)
        val labels = HashMap<Long, Boolean>()
        val label = Regex("""label\t(\d+)\t([01])""")
        val message = Regex("""Row: \d+ _id=(\d+), hex\(body\)=([0-9A-Fa-f]*)""")
        val outcomes = IntArray(4)
        var feedbackComplete = false
        System.`in`.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { line ->
                if (!feedbackComplete) {
                    if (line == "feedback_complete") feedbackComplete = true
                    else {
                        val (id, spam) = checkNotNull(label.matchEntire(line)) { "Unexpected feedback format" }.destructured
                        labels[id.toLong()] = spam == "1"
                    }
                } else {
                    val (rawId, hex) = checkNotNull(message.matchEntire(line)) { "Unexpected provider row format" }.destructured
                    val expected = labels.remove(rawId.toLong()) ?: return@forEach
                    check(hex.length % 2 == 0)
                    val body = ByteArray(hex.length / 2) { index ->
                        val offset = index * 2
                        (hex[offset].digitToInt(16) * 16 + hex[offset + 1].digitToInt(16)).toByte()
                    }.toString(Charsets.UTF_8)
                    val actual = OfflineMessageClassifier.classifyHistory(body, null)?.decision?.archive == true
                    outcomes[(if (expected) 2 else 0) + if (actual) 1 else 0]++
                }
            }
        }
        check(feedbackComplete)
        println("reviewed_incoming=${outcomes.sum()}")
        println("feedback_without_current_incoming=${labels.size}")
        println("true_negative=${outcomes[0]}")
        println("false_positive=${outcomes[1]}")
        println("false_negative=${outcomes[2]}")
        println("true_positive=${outcomes[3]}")
    }

    private fun feedback() {
        val options = SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        SQLiteDatabase.openDatabase("databases/sms-metadata.db", null, options).use { db ->
            db.rawQuery("SELECT smsId, spam FROM sms_feedback WHERE spam IN (0, 1)", null).use { cursor ->
                while (cursor.moveToNext()) {
                    println("label\t${cursor.getLong(0)}\t${cursor.getInt(1)}")
                }
            }
        }
        println("feedback_complete")
    }
}
