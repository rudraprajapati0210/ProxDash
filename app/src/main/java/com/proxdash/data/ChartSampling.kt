package com.proxdash.data

/** Bounded chart work; a bucket containing missing data remains a visible gap. */
fun chartSamples(points: List<Pair<Long, Double?>>, limit: Int = 240): List<Pair<Long, Double?>> {
    require(limit >= 3)
    if (points.size <= limit) return points
    val interior = points.subList(1, points.lastIndex)
    val bucketSize = (interior.size + limit - 3) / (limit - 2)
    return buildList {
        add(points.first())
        interior.chunked(bucketSize).forEach { bucket ->
            add(bucket.firstOrNull { it.second == null } ?: bucket.maxBy { it.second ?: Double.NEGATIVE_INFINITY })
        }
        add(points.last())
    }
}
