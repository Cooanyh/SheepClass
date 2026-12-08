package com.sheepclass.app.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sheepclass.app.llm.MindMapNode
import kotlin.math.max

private data class PositionedNode(
    val title: String,
    val depth: Int,
    val branchIndex: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val children: List<PositionedNode>
)

@Composable
fun MindMapSection(
    rootNode: MindMapNode,
    modifier: Modifier = Modifier
) {
    var showOutlineMode by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (showOutlineMode) "大纲树视图" else "双指缩放 · 单指拖拽查看",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !showOutlineMode,
                    onClick = { showOutlineMode = false },
                    leadingIcon = {
                        Icon(Icons.Rounded.AccountTree, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("导图", maxLines = 1, softWrap = false) }
                )
                FilterChip(
                    selected = showOutlineMode,
                    onClick = { showOutlineMode = true },
                    leadingIcon = {
                        Icon(Icons.Rounded.FormatListBulleted, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("大纲", maxLines = 1, softWrap = false) }
                )
            }
        }

        if (showOutlineMode) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MindMapOutlineTree(node = rootNode, depth = 0)
                Spacer(modifier = Modifier.height(24.dp))
            }
        } else {
            InteractiveMindMapCanvas(
                rootNode = rootNode,
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f)
            )
        }
    }
}

@Composable
private fun InteractiveMindMapCanvas(
    rootNode: MindMapNode,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val outlineColor = MaterialTheme.colorScheme.outline

    val branchPalette = remember(primaryColor) {
        listOf(
            Color(0xFF0EA5E9),
            Color(0xFF10B981),
            Color(0xFFF59E0B),
            Color(0xFF8B5CF6),
            Color(0xFFEC4899),
            Color(0xFF14B8A6)
        )
    }

    val positionedRoot = remember(rootNode) {
        layoutTree(rootNode, textMeasurer)
    }

    var scale by remember(rootNode) { mutableFloatStateOf(0.85f) }
    var offset by remember(rootNode) { mutableStateOf(Offset(40f, 120f)) }

    Box(
        modifier = modifier
            .clipToBounds()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(rootNode) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(0.4f, 2.6f)
                    scale = newScale
                    offset += pan
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            withTransform({
                translate(left = offset.x, top = offset.y)
                scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
            }) {
                drawConnections(
                    node = positionedRoot,
                    palette = branchPalette,
                    defaultColor = primaryColor
                )
                drawNodes(
                    node = positionedRoot,
                    textMeasurer = textMeasurer,
                    palette = branchPalette,
                    primaryColor = primaryColor,
                    onPrimaryColor = onPrimaryColor,
                    surfaceColor = surfaceColor,
                    onSurfaceColor = onSurfaceColor,
                    outlineColor = outlineColor
                )
            }
        }

        FloatingActionButton(
            onClick = {
                scale = 0.85f
                offset = Offset(40f, 120f)
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 2.dp)
        ) {
            Icon(Icons.Rounded.CenterFocusStrong, contentDescription = "重置视角")
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawConnections(
    node: PositionedNode,
    palette: List<Color>,
    defaultColor: Color
) {
    val startX = node.x + node.width
    val startY = node.y + node.height / 2f

    for (child in node.children) {
        val endX = child.x
        val endY = child.y + child.height / 2f
        val controlX = (startX + endX) / 2f
        val color = palette[child.branchIndex % palette.size].copy(alpha = 0.72f)

        val path = Path().apply {
            moveTo(startX, startY)
            cubicTo(
                controlX, startY,
                controlX, endY,
                endX, endY
            )
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = if (node.depth == 0) 3.5f else 2.5f)
        )
        drawConnections(child, palette, defaultColor)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawNodes(
    node: PositionedNode,
    textMeasurer: TextMeasurer,
    palette: List<Color>,
    primaryColor: Color,
    onPrimaryColor: Color,
    surfaceColor: Color,
    onSurfaceColor: Color,
    outlineColor: Color
) {
    val branchColor = palette[node.branchIndex % palette.size]
    val isRoot = node.depth == 0
    val boxColor = when {
        isRoot -> primaryColor
        node.depth == 1 -> branchColor.copy(alpha = 0.14f)
        else -> surfaceColor
    }
    val borderColor = when {
        isRoot -> outlineColor.copy(alpha = 0.6f)
        node.depth == 1 -> branchColor.copy(alpha = 0.65f)
        else -> outlineColor
    }
    val textColor = when {
        isRoot -> onPrimaryColor
        else -> onSurfaceColor
    }

    drawRoundRect(
        color = boxColor,
        topLeft = Offset(node.x, node.y),
        size = Size(node.width, node.height),
        cornerRadius = CornerRadius(18f, 18f)
    )
    drawRoundRect(
        color = borderColor,
        topLeft = Offset(node.x, node.y),
        size = Size(node.width, node.height),
        cornerRadius = CornerRadius(18f, 18f),
        style = Stroke(width = if (isRoot) 1.5f else 2f)
    )

    val textStyle = TextStyle(
        color = textColor,
        fontSize = if (isRoot) 15.sp else if (node.depth == 1) 13.5.sp else 12.5.sp,
        fontWeight = if (isRoot || node.depth == 1) FontWeight.SemiBold else FontWeight.Normal
    )
    val measured = textMeasurer.measure(
        text = node.title,
        style = textStyle,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        constraints = Constraints(maxWidth = (node.width - 28f).toInt().coerceAtLeast(40))
    )
    drawText(
        textLayoutResult = measured,
        topLeft = Offset(
            x = node.x + (node.width - measured.size.width) / 2f,
            y = node.y + (node.height - measured.size.height) / 2f
        )
    )

    for (child in node.children) {
        drawNodes(
            node = child,
            textMeasurer = textMeasurer,
            palette = palette,
            primaryColor = primaryColor,
            onPrimaryColor = onPrimaryColor,
            surfaceColor = surfaceColor,
            onSurfaceColor = onSurfaceColor,
            outlineColor = outlineColor
        )
    }
}

private fun layoutTree(
    root: MindMapNode,
    textMeasurer: TextMeasurer
): PositionedNode {
    val hGap = 78f
    val vGap = 24f

    fun measureNodeSize(title: String, depth: Int): Pair<Float, Float> {
        val style = TextStyle(
            fontSize = if (depth == 0) 15.sp else if (depth == 1) 13.5.sp else 12.5.sp,
            fontWeight = if (depth <= 1) FontWeight.SemiBold else FontWeight.Normal
        )
        val maxTextW = if (depth == 0) 240 else 220
        val res = textMeasurer.measure(
            text = title.ifBlank { "主题" },
            style = style,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            constraints = Constraints(maxWidth = maxTextW)
        )
        val w = (res.size.width + 36f).coerceIn(110f, 280f)
        val h = (res.size.height + 24f).coerceAtLeast(52f)
        return w to h
    }

    fun subtreeHeight(node: MindMapNode, depth: Int): Float {
        val (_, selfH) = measureNodeSize(node.title, depth)
        if (node.children.isEmpty()) return selfH
        var childrenTotal = 0f
        node.children.forEachIndexed { idx, child ->
            childrenTotal += subtreeHeight(child, depth + 1)
            if (idx > 0) childrenTotal += vGap
        }
        return max(selfH, childrenTotal)
    }

    fun place(
        node: MindMapNode,
        depth: Int,
        branchIndex: Int,
        x: Float,
        topY: Float
    ): PositionedNode {
        val (w, h) = measureNodeSize(node.title, depth)
        val totalH = subtreeHeight(node, depth)
        val selfY = topY + (totalH - h) / 2f

        val childList = ArrayList<PositionedNode>(node.children.size)
        if (node.children.isNotEmpty()) {
            val childX = x + w + hGap
            var curY = topY
            node.children.forEachIndexed { idx, child ->
                val childBranch = if (depth == 0) idx else branchIndex
                val ch = subtreeHeight(child, depth + 1)
                childList.add(place(child, depth + 1, childBranch, childX, curY))
                curY += ch + vGap
            }
        }

        return PositionedNode(
            title = node.title,
            depth = depth,
            branchIndex = branchIndex,
            x = x,
            y = selfY,
            width = w,
            height = h,
            children = childList
        )
    }

    return place(root, depth = 0, branchIndex = 0, x = 0f, topY = 0f)
}

@Composable
private fun MindMapOutlineTree(
    node: MindMapNode,
    depth: Int
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = (depth * 14).dp),
        shape = RoundedCornerShape(12.dp),
        color = if (depth == 0) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
    ) {
        Text(
            text = node.title,
            style = if (depth == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            fontWeight = if (depth <= 1) FontWeight.SemiBold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }
    for (child in node.children) {
        MindMapOutlineTree(node = child, depth = depth + 1)
    }
}
