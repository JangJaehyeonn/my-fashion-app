package com.fashionapp.ui.common

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

private val CollageShape = RoundedCornerShape(12.dp)
private val PieceCardShape = RoundedCornerShape(8.dp)
private const val NEW_BADGE = "새 옷"
const val REVIVED_CHIP = "오랜만이에요"
const val CANDIDATE_CHIP = "살까 고민 중"

/**
 * FR-40 '코디 그림': the outfit's photos laid flat on one beige sheet without overlapping.
 * The size comes from [modifier] (home card ~420dp tall, result grid ~236dp tall).
 */
@Composable
fun OutfitCollage(pieces: List<CollagePiece>, modifier: Modifier = Modifier) {
    val placed = remember(pieces) { OutfitCollageLayout.place(pieces) }
    val description = remember(pieces) { OutfitCollageText.contentDescription(pieces) }
    BoxWithConstraints(
        modifier
            .clip(CollageShape)
            .background(WearonColors.Beige)
            .clearAndSetSemantics { contentDescription = description }
    ) {
        placed.forEach { (piece, rect) ->
            CollagePieceView(
                piece = piece,
                modifier = Modifier
                    .offset(x = maxWidth * rect.left, y = maxHeight * rect.top)
                    .size(width = maxWidth * rect.width, height = maxHeight * rect.height)
            )
        }
        if (pieces.any { it.isNew }) NewBadge(Modifier.align(Alignment.TopStart).padding(6.dp))
    }
}

/** One piece fitted (contain) in its box. Opaque photos sit on a small white card; cut-outs are drawn as is. */
@Composable
private fun CollagePieceView(piece: CollagePiece, modifier: Modifier) {
    var transparent by remember(piece.image) { mutableStateOf<Boolean?>(null) }
    val outline = if (piece.isNew) Modifier.border(2.dp, WearonColors.Accent, PieceCardShape) else Modifier
    val card = if (transparent == false) {
        Modifier.shadow(3.dp, PieceCardShape).clip(PieceCardShape).background(WearonColors.White).padding(4.dp)
    } else {
        Modifier
    }
    Box(modifier.then(outline).padding(if (piece.isNew) 3.dp else 0.dp).then(card)) {
        if (piece.image != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(piece.image)
                    .allowHardware(false) // the corner pixels must be readable
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = { state -> transparent = cornersTransparent(state.result.drawable.toBitmap()) },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private fun cornersTransparent(bitmap: Bitmap): Boolean =
    ImageTransparency.hasTransparentCorners(bitmap.width, bitmap.height) { x, y -> bitmap.getPixel(x, y) ushr 24 }

@Composable
private fun NewBadge(modifier: Modifier) {
    Text(
        NEW_BADGE,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        color = Color.White,
        modifier = modifier.clip(WearonShapes.Image).background(WearonColors.Accent)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

/**
 * FR-40 name chips under the collage. The revived piece (FR-29) gets a brown dot and "오랜만이에요".
 * FR-49: the candidate piece ([candidateKey]) gets a pink dot and "살까 고민 중".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OutfitNameChips(
    pieces: List<CollagePiece>,
    revivedKey: String? = null,
    modifier: Modifier = Modifier,
    candidateKey: String? = null
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        pieces.forEach { piece ->
            when (piece.key) {
                candidateKey -> NameChip(piece.name, CANDIDATE_CHIP, WearonColors.CandidatePink)
                revivedKey -> NameChip(piece.name, REVIVED_CHIP, WearonColors.Accent)
                else -> NameChip(piece.name, mark = null, color = WearonColors.Ink)
            }
        }
    }
}

@Composable
private fun NameChip(name: String, mark: String?, color: Color) {
    Row(
        Modifier.border(1.dp, WearonColors.Line, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (mark != null) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(4.dp))
        }
        Text(
            if (mark != null) "$name · $mark" else name,
            fontSize = 12.sp,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
