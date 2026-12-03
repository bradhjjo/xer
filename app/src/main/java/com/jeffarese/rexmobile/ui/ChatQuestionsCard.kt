package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.chat.QA

@Composable
internal fun ChatQuestionsCard(answers: List<QA>, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier.fillMaxWidth().background(ChatLook.composer, shape)
            .border(1.dp, ChatLook.composerEdge, shape).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Questions", style = ChatLook.toolLine, color = ChatLook.icon)
        for ((question, answer, notes) in answers) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(question, style = ChatLook.body, color = ChatLook.icon)
                Text(answer, style = ChatLook.body)
                notes?.let { Text(it, style = ChatLook.toolLine, color = ChatLook.muted) }
            }
        }
    }
}
