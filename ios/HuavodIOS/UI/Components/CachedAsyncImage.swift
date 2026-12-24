import ImageIO
import SwiftUI
import UIKit

final class ImageMemoryCache {
    static let shared = ImageMemoryCache()
    private let cache = NSCache<NSString, UIImage>()

    private init() {
        cache.countLimit = 120
        cache.totalCostLimit = 40 * 1024 * 1024
    }

    func image(for key: String) -> UIImage? {
        cache.object(forKey: key as NSString)
    }

    func set(_ image: UIImage, for key: String) {
        let cost = Int(image.size.width * image.size.height * 4)
        cache.setObject(image, forKey: key as NSString, cost: cost)
    }
}

struct CachedAsyncImage: View {
    let urlString: String?
    let maxPixelSize: CGFloat
    var placeholderTitle: String = ""

    @State private var loadedImage: UIImage?
    @State private var currentKey: String = ""

    var body: some View {
        Group {
            if let img = loadedImage {
                Image(uiImage: img)
                    .resizable()
                    .scaledToFill()
            } else {
                ZStack {
                    AppTheme.bgCard
                    if !placeholderTitle.isEmpty {
                        Text(placeholderTitle)
                            .font(.caption)
                            .foregroundColor(AppTheme.textSecondary)
                            .multilineTextAlignment(.center)
                            .lineLimit(3)
                            .padding(8)
                    }
                }
            }
        }
        .task(id: urlString) {
            await load()
        }
    }

    @MainActor
    private func load() async {
        guard let urlString, !urlString.isEmpty, let url = URL(string: urlString) else {
            loadedImage = nil
            return
        }
        let key = "\(Int(maxPixelSize)):\(urlString)"
        if key == currentKey && loadedImage != nil { return }
        currentKey = key

        if let cached = ImageMemoryCache.shared.image(for: key) {
            loadedImage = cached
            return
        }

        var req = URLRequest(url: url)
        req.setValue(HuavodApi.userAgent, forHTTPHeaderField: "User-Agent")
        req.timeoutInterval = 15

        do {
            let (data, resp) = try await URLSession.shared.data(for: req)
            guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return }
            let targetMax = maxPixelSize
            let decoded: UIImage? = await Task.detached(priority: .utility) {
                downsample(data: data, maxPixelSize: targetMax)
            }.value
            if let decoded {
                ImageMemoryCache.shared.set(decoded, for: key)
                if !Task.isCancelled && currentKey == key {
                    loadedImage = decoded
                }
            }
        } catch {
            // Keep placeholder silently on image load failure
        }
    }
}

private func downsample(data: Data, maxPixelSize: CGFloat) -> UIImage? {
    let opts: [CFString: Any] = [kCGImageSourceShouldCache: false]
    guard let src = CGImageSourceCreateWithData(data as CFData, opts as CFDictionary) else {
        return UIImage(data: data)
    }
    let thumbOpts: [CFString: Any] = [
        kCGImageSourceCreateThumbnailFromImageAlways: true,
        kCGImageSourceShouldCacheImmediately: true,
        kCGImageSourceCreateThumbnailWithTransform: true,
        kCGImageSourceThumbnailMaxPixelSize: maxPixelSize,
    ]
    guard let cg = CGImageSourceCreateThumbnailAtIndex(src, 0, thumbOpts as CFDictionary) else {
        return UIImage(data: data)
    }
    return UIImage(cgImage: cg)
}
