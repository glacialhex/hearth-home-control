// Renders the Hearth app icon (1024 x 1024, opaque PNG) with Core Graphics.
//   swift app/scripts/make_icon.swift app/Hearth/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon.png
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let size = 1024
let out = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "AppIcon.png"

func rgb(_ hex: UInt32, _ a: CGFloat = 1) -> CGColor {
    CGColor(srgbRed: CGFloat((hex >> 16) & 0xFF) / 255,
            green: CGFloat((hex >> 8) & 0xFF) / 255,
            blue: CGFloat(hex & 0xFF) / 255, alpha: a)
}

let space = CGColorSpace(name: CGColorSpace.sRGB)!
let ctx = CGContext(data: nil, width: size, height: size, bitsPerComponent: 8, bytesPerRow: 0,
                    space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
// Work in top-left coordinates like a design tool.
ctx.translateBy(x: 0, y: CGFloat(size))
ctx.scaleBy(x: 1, y: -1)

// Background: deep night-blue gradient.
let bg = CGGradient(colorsSpace: space, colors: [rgb(0x23284A), rgb(0x0C0E1C)] as CFArray, locations: [0, 1])!
ctx.drawLinearGradient(bg, start: CGPoint(x: 512, y: 0), end: CGPoint(x: 512, y: 1024), options: [])

// Warm ember glow behind the flame.
let glow = CGGradient(colorsSpace: space,
                      colors: [rgb(0xFF9A3C, 0.62), rgb(0xFF7A1A, 0.22), rgb(0xFF7A1A, 0)] as CFArray,
                      locations: [0, 0.45, 1])!
ctx.drawRadialGradient(glow, startCenter: CGPoint(x: 512, y: 650), startRadius: 0,
                       endCenter: CGPoint(x: 512, y: 650), endRadius: 420, options: [])

// House outline.
let house = CGMutablePath()
house.move(to: CGPoint(x: 206, y: 476))
house.addLine(to: CGPoint(x: 512, y: 214))
house.addLine(to: CGPoint(x: 818, y: 476))
house.move(to: CGPoint(x: 296, y: 404))
house.addLine(to: CGPoint(x: 296, y: 818))
house.addLine(to: CGPoint(x: 728, y: 818))
house.addLine(to: CGPoint(x: 728, y: 404))
ctx.saveGState()
ctx.setShadow(offset: .zero, blur: 28, color: rgb(0x000000, 0.35))
ctx.addPath(house)
ctx.setLineWidth(66)
ctx.setLineCap(.round)
ctx.setLineJoin(.round)
ctx.setStrokeColor(rgb(0xFFF4E4))
ctx.strokePath()
ctx.restoreGState()

// Flame: a teardrop with a gradient, and a brighter inner core.
func flame(cx: CGFloat, top: CGFloat, bottom: CGFloat, halfWidth w: CGFloat) -> CGPath {
    let p = CGMutablePath()
    let h = bottom - top
    p.move(to: CGPoint(x: cx, y: top))
    p.addCurve(to: CGPoint(x: cx + w, y: top + h * 0.66),
               control1: CGPoint(x: cx + w * 0.55, y: top + h * 0.26),
               control2: CGPoint(x: cx + w, y: top + h * 0.42))
    p.addCurve(to: CGPoint(x: cx, y: bottom),
               control1: CGPoint(x: cx + w, y: top + h * 0.86),
               control2: CGPoint(x: cx + w * 0.58, y: bottom))
    p.addCurve(to: CGPoint(x: cx - w, y: top + h * 0.66),
               control1: CGPoint(x: cx - w * 0.58, y: bottom),
               control2: CGPoint(x: cx - w, y: top + h * 0.86))
    p.addCurve(to: CGPoint(x: cx, y: top),
               control1: CGPoint(x: cx - w, y: top + h * 0.42),
               control2: CGPoint(x: cx - w * 0.55, y: top + h * 0.26))
    p.closeSubpath()
    return p
}

let outer = flame(cx: 512, top: 492, bottom: 758, halfWidth: 104)
ctx.saveGState()
ctx.addPath(outer)
ctx.clip()
let fire = CGGradient(colorsSpace: space, colors: [rgb(0xFFD36B), rgb(0xFF8A24), rgb(0xF05A1A)] as CFArray,
                      locations: [0, 0.55, 1])!
ctx.drawLinearGradient(fire, start: CGPoint(x: 512, y: 492), end: CGPoint(x: 512, y: 758), options: [])
ctx.restoreGState()

let inner = flame(cx: 512, top: 606, bottom: 744, halfWidth: 52)
ctx.saveGState()
ctx.addPath(inner)
ctx.clip()
let core = CGGradient(colorsSpace: space, colors: [rgb(0xFFF7D6), rgb(0xFFD57A)] as CFArray, locations: [0, 1])!
ctx.drawLinearGradient(core, start: CGPoint(x: 512, y: 606), end: CGPoint(x: 512, y: 744), options: [])
ctx.restoreGState()

let image = ctx.makeImage()!
let url = URL(fileURLWithPath: out)
let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil)!
CGImageDestinationAddImage(dest, image, nil)
guard CGImageDestinationFinalize(dest) else { fatalError("could not write \(out)") }
print("wrote \(out)")
