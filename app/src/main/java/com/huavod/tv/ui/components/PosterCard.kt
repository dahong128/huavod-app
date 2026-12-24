package com.huavod.tv.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.huavod.tv.data.HuavodApi
import com.huavod.tv.data.Vod

private val CardBgColor = Color(0xFF1E222E)
private val FocusedBorderColor = Color(0xFFE50914)
private val RemarkBgColor = Color(0xCC000000)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PosterCard(
    vod: Vod,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val context = LocalContext.current

    Column(
        modifier = modifier.width(150.dp)
    ) {
        Card(
            onClick = onClick,
            modifier = Modifier
                .width(150.dp)
                .height(225.dp)
                .onFocusChanged { focused = it.isFocused },
            scale = CardDefaults.scale(focusedScale = 1.08f),
            shape = CardDefaults.shape(RoundedCornerShape(8.dp)),
            border = CardDefaults.border(
                focusedBorder = Border(
                    border = BorderStroke(2.5.dp, FocusedBorderColor),
                    shape = RoundedCornerShape(8.dp)
                )
            ),
            colors = CardDefaults.colors(containerColor = CardBgColor)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (!vod.poster.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(vod.poster)
                            .addHeader("User-Agent", HuavodApi.USER_AGENT)
                            .size(300, 450)
                            .crossfade(true)
                            .build(),
                        contentDescription = vod.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(CardBgColor)
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = vod.title,
                            color = Color(0xFFCCCCCC),
                            fontSize = 14.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                if (!vod.remark.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .background(RemarkBgColor, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = vod.remark,
                            color = Color(0xFFFFD166),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = vod.title,
            color = if (focused) Color.White else Color(0xFFB8BDC9),
            fontSize = 13.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp)
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun WideCard(
    vod: Vod,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val context = LocalContext.current

    Column(
        modifier = modifier.width(280.dp)
    ) {
        Card(
            onClick = onClick,
            modifier = Modifier
                .width(280.dp)
                .height(158.dp)
                .onFocusChanged { focused = it.isFocused },
            scale = CardDefaults.scale(focusedScale = 1.07f),
            shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
            border = CardDefaults.border(
                focusedBorder = Border(
                    border = BorderStroke(2.5.dp, FocusedBorderColor),
                    shape = RoundedCornerShape(10.dp)
                )
            ),
            colors = CardDefaults.colors(containerColor = CardBgColor)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (!vod.poster.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(vod.poster)
                            .addHeader("User-Agent", HuavodApi.USER_AGENT)
                            .size(560, 316)
                            .crossfade(true)
                            .build(),
                        contentDescription = vod.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color(0xCC000000))
                            )
                        )
                )
                Text(
                    text = vod.title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
                if (!vod.remark.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .background(RemarkBgColor, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = vod.remark,
                            color = Color(0xFFFFD166),
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = vod.title,
            color = if (focused) Color.White else Color(0xFFB8BDC9),
            fontSize = 13.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp)
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun RankCard(
    rank: Int,
    vod: Vod,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val badgeColor = when (rank) {
        1 -> Color(0xFFE50914)
        2 -> Color(0xFFD97706)
        3 -> Color(0xFF0284C7)
        else -> Color(0xFF2E3446)
    }

    Card(
        onClick = onClick,
        modifier = modifier
            .width(230.dp)
            .height(74.dp)
            .onFocusChanged { focused = it.isFocused },
        scale = CardDefaults.scale(focusedScale = 1.06f),
        shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
        border = CardDefaults.border(
            focusedBorder = Border(
                border = BorderStroke(2.5.dp, FocusedBorderColor),
                shape = RoundedCornerShape(10.dp)
            )
        ),
        colors = CardDefaults.colors(containerColor = CardBgColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .height(32.dp)
                    .background(badgeColor, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "NO.$rank",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = vod.title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!vod.remark.isNullOrBlank()) {
                    Text(
                        text = vod.remark,
                        color = Color(0xFF9EA4B3),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
