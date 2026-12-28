package com.maxrave.simpmusic.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.ripple
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * The app's answer to a finger: what is pressed sinks a little and springs back, with the usual ripple.
 * Very large surfaces stay still, so a tap on a backdrop does not move the whole screen.
 */
object PressIndication : IndicationNodeFactory {
    private val ripple = ripple()

    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource, ripple)

    override fun hashCode(): Int = 1

    override fun equals(other: Any?): Boolean = other === this
}

private class PressNode(
    private val interactions: InteractionSource,
    ripple: IndicationNodeFactory,
) : DelegatingNode(),
    DrawModifierNode {
    private val sunk = Animatable(1f)

    init {
        delegate(ripple.create(interactions))
    }

    override fun onAttach() {
        coroutineScope.launch {
            interactions.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> launch { sunk.animateTo(0.965f, tween(90)) }
                    is PressInteraction.Release, is PressInteraction.Cancel ->
                        launch { sunk.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow)) }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val factor = if (size.height > 240.dp.toPx()) 1f else sunk.value
        if (factor == 1f) {
            drawContent()
        } else {
            scale(factor) { this@draw.drawContent() }
        }
    }
}
