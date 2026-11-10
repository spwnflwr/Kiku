import SwiftUI

private let center: CGFloat = 512
private let barWidth: CGFloat = 52
private let markLeft: CGFloat = 246
private let markTop: CGFloat = 202
private let markWidth: CGFloat = 532
private let markHeight: CGFloat = 620

/// One stroke of the mark, as a centre line on the 1024 grid of docs/logo.svg. It draws outward from its point nearest the middle.
private struct Bar {
    let x0, y0, x1, y1: CGFloat

    private var originX: CGFloat { min(max(center, x0), x1) }
    private var originY: CGFloat { min(max(center, y0), y1) }
    private var start: CGFloat { hypot(originX - center, originY - center) / 240 * 0.4 } // the centre bar leads, the outer ones finish last

    func drawn(_ progress: CGFloat) -> CGFloat { min(max((progress - start) / 0.6, 0), 1) }

    func rect(_ drawn: CGFloat) -> CGRect {
        let fromX = originX + (x0 - originX) * drawn, toX = originX + (x1 - originX) * drawn
        let fromY = originY + (y0 - originY) * drawn, toY = originY + (y1 - originY) * drawn
        let half = barWidth / 2
        return x0 == x1
            ? CGRect(x: fromX - half, y: fromY, width: barWidth, height: toY - fromY)
            : CGRect(x: fromX, y: fromY - half, width: toX - fromX, height: barWidth)
    }
}

private let bars = [
    Bar(x0: 512, y0: 202, x1: 512, y1: 822), // centre
    Bar(x0: 392, y0: 307, x1: 392, y1: 468), // inner, above and below the sliders
    Bar(x0: 392, y0: 556, x1: 392, y1: 717),
    Bar(x0: 632, y0: 307, x1: 632, y1: 468),
    Bar(x0: 632, y0: 556, x1: 632, y1: 717),
    Bar(x0: 316, y0: 512, x1: 468, y1: 512), // sliders
    Bar(x0: 556, y0: 512, x1: 708, y1: 512),
    Bar(x0: 272, y0: 387, x1: 272, y1: 637), // outer
    Bar(x0: 752, y0: 387, x1: 752, y1: 637),
]

/// The Kiku mark. `progress` below 1 draws each bar only part of the way, so the mark forms from the centre out.
private struct LogoShape: Shape {
    var progress: CGFloat

    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    func path(in rect: CGRect) -> Path {
        let scale = rect.width / markWidth
        var path = Path()
        for bar in bars {
            let drawn = bar.drawn(progress)
            if drawn > 0 { path.addRect(bar.rect(drawn)) }
        }
        return path
            .applying(CGAffineTransform(translationX: -markLeft, y: -markTop))
            .applying(CGAffineTransform(scaleX: scale, y: scale))
            .applying(CGAffineTransform(translationX: rect.minX, y: rect.minY))
    }
}

struct LogoMark: View {
    var progress: CGFloat = 1
    var color = Color.white

    var body: some View {
        LogoShape(progress: progress)
            .fill(color)
            .aspectRatio(markWidth / markHeight, contentMode: .fit)
            .accessibilityHidden(true)
    }
}

/// Launch animation: the strokes draw themselves in as the mark swings level, then the name and credit fade up.
struct LogoSplash: View {
    let onFinished: () -> Void
    @State private var draw: CGFloat = 0
    @State private var turn: Double = -60
    @State private var grow: CGFloat = 0.6
    @State private var reveal = false

    var body: some View {
        ZStack {
            Color.kikuBg.ignoresSafeArea()
            VStack(spacing: 30) {
                LogoMark(progress: draw)
                    .frame(width: 118)
                    .rotationEffect(.degrees(turn))
                    .scaleEffect(grow)
                    .opacity(min(draw * 4, 1))
                Text("Kiku")
                    .font(.system(size: 30, weight: .bold))
                    .tracking(0.5)
                    .opacity(reveal ? 1 : 0)
                    .offset(y: reveal ? 0 : 14)
            }
            VStack {
                Spacer()
                Text("Made by hannya-man")
                    .font(.system(size: 13))
                    .foregroundStyle(Color.kikuSubtle)
                    .opacity(reveal ? 1 : 0)
                    .padding(.bottom, 44)
            }
        }
        .task {
            withAnimation(.timingCurve(0.22, 1, 0.36, 1, duration: 1.3)) { turn = 0 }
            withAnimation(.spring(response: 1.1, dampingFraction: 0.55)) { grow = 1 }
            withAnimation(.timingCurve(0.65, 0, 0.35, 1, duration: 1.3)) { draw = 1 }
            withAnimation(.easeOut(duration: 0.45).delay(1)) { reveal = true }
            try? await Task.sleep(nanoseconds: 1_950_000_000)
            onFinished()
        }
    }
}
