package com.dietoptimizer.android.ui.viewmodel

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Одноразові події для екрана (наприклад, повідомлення «Страву успішно замінено»). Без replay: подію отримує
 * лише екран, що слухає саме зараз, і лише один раз; якщо ніхто не слухає, вона відкидається і не з'явиться
 * пізніше на іншому екрані, як це було з полем стану, яке очищалося лише після показу.
 */
class OneShotEvents<T> {
    private val flow = MutableSharedFlow<T>(replay = 0, extraBufferCapacity = 1)

    val events: SharedFlow<T> = flow.asSharedFlow()

    /** true, якщо подію прийняв хоча б один слухач. */
    fun send(event: T): Boolean = flow.subscriptionCount.value > 0 && flow.tryEmit(event)
}
