package com.twintake.camera.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.twintake.camera.domain.FileNaming
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.projectStore by preferencesDataStore(name = "twintake_projects")

/** Project folders + per-project take counters. Takes are organized as Movies/TwinTake/<project>. */
class ProjectRepository(private val context: Context) {

    private val projectsKey = stringSetPreferencesKey("projects")
    private fun takeKey(project: String) = intPreferencesKey("take_" + FileNaming.sanitizeProject(project))

    val projects: Flow<List<String>> = context.projectStore.data.map { p ->
        (p[projectsKey] ?: setOf("My Project")).toList().sorted()
    }

    suspend fun create(name: String) {
        val safe = FileNaming.sanitizeProject(name)
        context.projectStore.edit { p ->
            val set = (p[projectsKey] ?: setOf("My Project")).toMutableSet()
            set.add(safe)
            p[projectsKey] = set
        }
    }

    /** Atomically reserves the next take number for a project (shared by both P and L files). */
    suspend fun nextTakeNumber(project: String): Int {
        var next = 1
        context.projectStore.edit { p ->
            val key = takeKey(project)
            next = (p[key] ?: 0) + 1
            p[key] = next
        }
        return next
    }
}
