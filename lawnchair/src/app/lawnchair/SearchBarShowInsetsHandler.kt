package app.lawnchair

import android.graphics.Insets
import android.os.Build
import android.view.WindowInsetsAnimationControlListener
import android.view.WindowInsetsAnimationController
import androidx.annotation.RequiresApi
import com.android.launcher3.anim.AnimatedFloat

@RequiresApi(Build.VERSION_CODES.R)
class SearchBarShowInsetsHandler(private val shiftRange: Float) : WindowInsetsAnimationControlListener {

    val progress = AnimatedFloat(this::updateInsets)
    private var animationController: WindowInsetsAnimationController? = null
    private var endedShown: Boolean? = null

    override fun onReady(controller: WindowInsetsAnimationController, types: Int) {
        // The IME controller can become ready after the drawer animation already ended.
        // Settle it right away instead of leaving the keyboard half shown or hidden.
        endedShown?.let {
            controller.finish(it)
            return
        }
        animationController = controller
    }

    override fun onFinished(controller: WindowInsetsAnimationController) {
        animationController = null
    }

    override fun onCancelled(controller: WindowInsetsAnimationController?) {
        animationController = null
    }

    private fun updateInsets() {
        val controller = animationController ?: return
        val shownBottomInset = controller.shownStateInsets.bottom
        val hiddenBottomInset = controller.hiddenStateInsets.bottom
        val targetBottomInset = (hiddenBottomInset + progress.value * shiftRange).toInt()
        val bottomInset = targetBottomInset.coerceIn(hiddenBottomInset, shownBottomInset)
        controller.setInsetsAndAlpha(
            Insets.of(0, 0, 0, bottomInset),
            1f,
            progress.value,
        )
    }

    /** Whether the IME controller was ready, i.e. whether the keyboard was really animated. */
    val isControlled get() = animationController != null

    fun onAnimationEnd() {
        val shown = progress.value >= 0.5f
        endedShown = shown
        animationController?.finish(shown)
    }
}
