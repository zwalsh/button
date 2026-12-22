package sh.zachwal.button.presser

class MultiPresserObserver(
    private val observers: List<PresserObserver>
) : PresserObserver {
    override suspend fun pressed(presser: Presser, press: PressKey) {
        observers.forEach {
            it.pressed(presser, press)
        }
    }

    override suspend fun released(presser: Presser, press: PressKey) {
        observers.forEach {
            it.released(presser, press)
        }
    }

    override suspend fun disconnected(presser: Presser) {
        observers.forEach {
            it.disconnected(presser)
        }
    }
}
