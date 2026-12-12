package io.github.ttvclient.api

data class SyncPlan(val keep: Map<String, Long>, val delete: List<Long>)

fun planSync(existing: List<Pair<String?, Long>>, wanted: Set<String>): SyncPlan {
    val keep = HashMap<String, Long>()
    val delete = ArrayList<Long>()
    for ((key, id) in existing) {
        if (key != null && key in wanted && key !in keep) keep[key] = id else delete += id
    }
    return SyncPlan(keep, delete)
}
