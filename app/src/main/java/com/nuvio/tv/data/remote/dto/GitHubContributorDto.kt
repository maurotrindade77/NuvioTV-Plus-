package com.nuvio.tv.data.remote.dto

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class UniqueContributionsResponseDto(
    val contributors: List<UniqueContributorDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class UniqueContributorDto(
    val name: String? = null,
    val avatar: String? = null,
    val profile: String? = null,
    val mobile: Int? = null,
    val tv: Int? = null,
    val web: Int? = null,
    val total: Int? = null
)
