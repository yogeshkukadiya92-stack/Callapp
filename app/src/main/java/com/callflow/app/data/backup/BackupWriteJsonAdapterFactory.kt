package com.callflow.app.data.backup

import com.callflow.app.data.remote.BackupWriteRequest
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Moshi
import java.lang.reflect.Type

/** SQL null columns must remain present so a restored row has its complete schema. */
object BackupWriteJsonAdapterFactory : JsonAdapter.Factory {
    override fun create(type: Type, annotations: Set<Annotation>, moshi: Moshi): JsonAdapter<*>? =
        if (type == BackupWriteRequest::class.java) moshi.nextAdapter<BackupWriteRequest>(this, type, annotations).serializeNulls()
        else null
}
