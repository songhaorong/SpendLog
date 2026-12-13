// Haorong Song  3184339
// sqlite, one table
// one helper for the whole app. I got tired of opening a new one on every page
// the id goes in as a ?, so it isn't stuck on the end of the sql

package com.haorong.spendlog

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class ExpenseDb private constructor(context: Context) {

    private val helper = Helper(context.applicationContext)

    companion object {
        private var shared: ExpenseDb? = null

        fun open(context: Context): ExpenseDb {
            synchronized(this) {
                val already = shared
                if (already != null) return already
                val created = ExpenseDb(context.applicationContext)
                shared = created
                return created
            }
        }
    }

    fun getAll(): ArrayList<Expense> {
        val list = ArrayList<Expense>()
        val db = helper.readableDatabase
        val c = db.rawQuery(
            "SELECT id, name, amount, category, date, note, latitude, longitude FROM expenses ORDER BY date DESC, id DESC",
            null,
        )
        while (c.moveToNext()) {
            list.add(readRow(c))
        }
        c.close()
        return list
    }

    fun getOne(id: Long): Expense? {
        val db = helper.readableDatabase
        val c = db.rawQuery(
            "SELECT id, name, amount, category, date, note, latitude, longitude FROM expenses WHERE id = ?",
            arrayOf(id.toString()),
        )
        if (!c.moveToFirst()) {
            c.close()
            return null
        }
        val row = readRow(c)
        c.close()
        return row
    }

    fun insert(
        name: String,
        amount: Double,
        category: String,
        date: String,
        note: String,
        lat: Double,
        lng: Double,
    ) {
        val db = helper.writableDatabase
        val cv = ContentValues()
        cv.put("name", name)
        cv.put("amount", amount)
        cv.put("category", category)
        cv.put("date", date)
        cv.put("note", note)
        cv.put("latitude", lat)
        cv.put("longitude", lng)
        db.insert("expenses", null, cv)
    }

    fun update(
        id: Long,
        name: String,
        amount: Double,
        category: String,
        date: String,
        note: String,
        lat: Double,
        lng: Double,
    ) {
        val db = helper.writableDatabase
        val cv = ContentValues()
        cv.put("name", name)
        cv.put("amount", amount)
        cv.put("category", category)
        cv.put("date", date)
        cv.put("note", note)
        cv.put("latitude", lat)
        cv.put("longitude", lng)
        db.update("expenses", cv, "id = ?", arrayOf(id.toString()))
    }

    fun delete(id: Long) {
        val db = helper.writableDatabase
        db.delete("expenses", "id = ?", arrayOf(id.toString()))
    }

    private fun readRow(c: Cursor): Expense {
        val note = c.getString(5)
        var lat: Double? = null
        var lng: Double? = null
        if (!c.isNull(6)) lat = c.getDouble(6)
        if (!c.isNull(7)) lng = c.getDouble(7)
        return Expense(
            c.getLong(0),
            c.getString(1),
            c.getDouble(2),
            c.getString(3),
            c.getString(4),
            if (note == null) "" else note,
            lat,
            lng,
        )
    }

    private class Helper(context: Context) : SQLiteOpenHelper(context, "spendlog.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE expenses (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "name TEXT, " +
                    "amount REAL, " +
                    "category TEXT, " +
                    "date TEXT, " +
                    "note TEXT, " +
                    "latitude REAL, " +
                    "longitude REAL)",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE expenses ADD COLUMN latitude REAL")
                db.execSQL("ALTER TABLE expenses ADD COLUMN longitude REAL")
            }
        }
    }
}
