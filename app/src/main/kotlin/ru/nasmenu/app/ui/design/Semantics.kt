package ru.nasmenu.app.ui.design

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

fun Modifier.semanticsHeading(): Modifier = semantics { heading() }
