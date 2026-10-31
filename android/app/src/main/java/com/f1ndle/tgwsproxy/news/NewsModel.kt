package com.f1ndle.tgwsproxy.news

data class NewsPost(
    val id: Long = 0L,
    val date: String = "",
    val author: String = "F1NDLE",
    val title: String = "",
    val text: String = "",
    val link: String? = null,
)
