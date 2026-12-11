
import AVFoundation

@MainActor
final class AudioPlayer {
    private var player: AVAudioPlayer?
    private let speech = AVSpeechSynthesizer()

    func play(clip: Data?, word: String, language: String) -> Bool {
        player?.stop()
        speech.stopSpeaking(at: .immediate)
        if let clip, let next = try? AVAudioPlayer(data: clip), next.play() {
            player = next
            return true
        }
        let locale = language == "ja" ? "ja-JP" : "en-US"
        guard !word.isEmpty, let voice = AVSpeechSynthesisVoice(language: locale) else { return false }
        let utterance = AVSpeechUtterance(string: word)
        utterance.voice = voice
        speech.speak(utterance)
        return true
    }
}
