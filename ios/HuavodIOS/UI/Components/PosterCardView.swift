import SwiftUI

struct PosterCardView: View {
    let vod: Vod
    var fixedWidth: CGFloat? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            ZStack(alignment: .bottomTrailing) {
                CachedAsyncImage(
                    urlString: vod.poster,
                    maxPixelSize: 450,
                    placeholderTitle: vod.title
                )
                .aspectRatio(2.0 / 3.0, contentMode: .fill)
                .frame(maxWidth: .infinity)
                .clipped()
                .background(AppTheme.bgCard)
                .cornerRadius(8)

                if let remark = vod.remark, !remark.isEmpty {
                    Text(remark)
                        .font(.system(size: 10, weight: .medium))
                        .foregroundColor(AppTheme.gold)
                        .lineLimit(1)
                        .padding(.horizontal, 5)
                        .padding(.vertical, 2)
                        .background(Color.black.opacity(0.78))
                        .cornerRadius(4)
                        .padding(5)
                }
            }

            Text(vod.title)
                .font(.system(size: 12))
                .foregroundColor(AppTheme.textSecondary)
                .lineLimit(1)
        }
        .frame(width: fixedWidth)
    }
}

struct WideCardView: View {
    let vod: Vod

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            CachedAsyncImage(
                urlString: vod.poster,
                maxPixelSize: 600,
                placeholderTitle: vod.title
            )
            .frame(width: 268, height: 150)
            .clipped()
            .background(AppTheme.bgCard)

            LinearGradient(
                colors: [.clear, Color.black.opacity(0.82)],
                startPoint: .center,
                endPoint: .bottom
            )

            Text(vod.title)
                .font(.system(size: 14, weight: .semibold))
                .foregroundColor(.white)
                .lineLimit(1)
                .padding(.horizontal, 10)
                .padding(.bottom, 8)

            if let remark = vod.remark, !remark.isEmpty {
                VStack {
                    HStack {
                        Spacer()
                        Text(remark)
                            .font(.system(size: 10, weight: .medium))
                            .foregroundColor(AppTheme.gold)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(Color.black.opacity(0.78))
                            .cornerRadius(4)
                            .padding(8)
                    }
                    Spacer()
                }
            }
        }
        .frame(width: 268, height: 150)
        .cornerRadius(10)
        .clipped()
    }
}

struct RankCardView: View {
    let rank: Int
    let vod: Vod

    private var badgeColor: Color {
        switch rank {
        case 1: return AppTheme.accentRed
        case 2: return Color(hex: 0xD97706)
        case 3: return Color(hex: 0x0284C7)
        default: return Color(hex: 0x2E3446)
        }
    }

    var body: some View {
        HStack(spacing: 10) {
            Text("NO.\(rank)")
                .font(.system(size: 12, weight: .bold))
                .foregroundColor(.white)
                .frame(width: 44, height: 28)
                .background(badgeColor)
                .cornerRadius(6)

            VStack(alignment: .leading, spacing: 2) {
                Text(vod.title)
                    .font(.system(size: 13, weight: .medium))
                    .foregroundColor(.white)
                    .lineLimit(1)
                if let remark = vod.remark, !remark.isEmpty {
                    Text(remark)
                        .font(.system(size: 11))
                        .foregroundColor(AppTheme.textMuted)
                        .lineLimit(1)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 12)
        .frame(width: 204, height: 64)
        .background(AppTheme.bgCard)
        .cornerRadius(10)
    }
}
