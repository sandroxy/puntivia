import BaiduMapAPI_Map
import CoreLocation
import PuntiviaLocation
import PuntiviaMap
import UIKit

/// Inspector geometry owns its appearance; provider defaults remain available to SDK consumers.
@MainActor enum InspectorGeometryRenderer {
    static let selectionID = "puntivia.selection"
    static let draftID = "puntivia.editor.preview"

    static func marker(_ id: String, point: GeoPoint, on map: PuntiviaMap, accent: UIColor, starred: Bool = false,
                       selected: Bool = false, title: String = "") throws {
        let annotation = BMKPointAnnotation()
        annotation.coordinate = CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
        let image = symbol(starred: starred, selected: selected, accent: accent)
        try map.putProviderAnnotations([id: annotation]) { _, annotation in
            let view = BMKAnnotationView(annotation: annotation, reuseIdentifier: "puntivia.geometry.point")
            view?.image = image
            // Location's visible tip is at y = 34 in a 36 pt image, including transparent padding.
            view?.centerOffset = CGPoint(x: 0, y: starred ? 0 : -16 * (selected ? 1.18 : 1))
            view?.canShowCallout = false
            view?.layer.zPosition = selected ? 12 : 10
            view?.accessibilityLabel = title
            return view
        }
    }

    static func symbol(starred: Bool, selected: Bool, accent: UIColor) -> UIImage {
        let scale: CGFloat = selected ? 1.18 : 1
        let size = starred ? CGSize(width: 30, height: 30) : CGSize(width: 26, height: 36)
        return UIGraphicsImageRenderer(size: CGSize(width: size.width * scale, height: size.height * scale)).image { context in
            context.cgContext.scaleBy(x: scale, y: scale)
            let path = UIBezierPath()
            if starred {
                for i in 0..<10 {
                    let angle = CGFloat(i) * .pi / 5 - .pi / 2
                    let radius: CGFloat = i.isMultiple(of: 2) ? 12 : 5.5
                    let p = CGPoint(x: 15 + cos(angle) * radius, y: 15 + sin(angle) * radius)
                    if i == 0 { path.move(to: p) } else { path.addLine(to: p) }
                }
                path.close(); path.lineJoinStyle = .round
                UIColor(red: 1, green: selected ? 0.79 : 0.72, blue: selected ? 0.12 : 0.08, alpha: 1).setFill()
            } else {
                path.move(to: CGPoint(x: 13, y: 34))
                path.addCurve(to: CGPoint(x: 22, y: 15), controlPoint1: CGPoint(x: 13, y: 34), controlPoint2: CGPoint(x: 22, y: 22))
                path.addArc(withCenter: CGPoint(x: 13, y: 15), radius: 9, startAngle: 0, endAngle: -.pi, clockwise: false)
                path.addCurve(to: CGPoint(x: 13, y: 34), controlPoint1: CGPoint(x: 4, y: 22), controlPoint2: CGPoint(x: 13, y: 34))
                path.close(); (selected ? UIColor.pvDestructive : accent).setFill()
            }
            path.fill()
            (starred && selected ? UIColor(red: 0.82, green: 0.48, blue: 0.03, alpha: 1) : .white).setStroke()
            path.lineWidth = starred && selected ? 1.8 : 1.3; path.stroke()
            if !starred { UIColor.white.setFill(); UIBezierPath(ovalIn: CGRect(x: 10, y: 12, width: 6, height: 6)).fill() }
        }
    }

    static func crosshair(accent: UIColor) -> UIImage {
        UIGraphicsImageRenderer(size: CGSize(width: 28, height: 28)).image { _ in
            let ring = UIBezierPath(ovalIn: CGRect(x: 5, y: 5, width: 18, height: 18))
            UIColor.white.setStroke(); ring.lineWidth = 4; ring.stroke()
            accent.setStroke(); ring.lineWidth = 1.5; ring.stroke()
            accent.setFill(); UIBezierPath(ovalIn: CGRect(x: 11.5, y: 11.5, width: 5, height: 5)).fill()
        }
    }

    static func draw(_ shape: InspectorDrawing.Shape, on map: PuntiviaMap, accent: UIColor, selected: Bool = false) throws {
        if shape.kind == .point, let point = shape.points.first {
            try marker(shape.id, point: point, on: map, accent: accent, starred: shape.starID != nil, selected: selected, title: shape.name)
        } else if shape.kind == .line {
            try map.putObject(shape.id, .line(shape.points, color: accent, width: selected ? 5 : 3), order: selected ? 9 : 7)
        } else if shape.kind == .polygon {
            try map.putObject(shape.id, .polygon(shape.points, fill: accent.withAlphaComponent(0.14), stroke: accent, width: selected ? 3.5 : 2), order: selected ? 4 : 3)
        } else if shape.kind == .circle, let center = shape.points.first, let radius = shape.radiusMeters {
            try map.putObject(shape.id, .circle(center, radiusMeters: radius, fill: accent.withAlphaComponent(0.14), stroke: accent, width: selected ? 3.5 : 2), order: selected ? 4 : 3)
        }
    }

    static func range(_ id: String, point: GeoPoint, meters: Int?, selected: Bool, on map: PuntiviaMap) throws {
        let key = id + ".range"
        guard let meters else { try map.removeObject(key); return }
        let center = CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
        guard let ring = BMKCircle(center: center, radius: Double(meters)) else {
            throw LocationProblem("invalidRadius", stage: "drawing")
        }
        let dark = map.view.traitCollection.userInterfaceStyle == .dark
        try map.putProviderOverlay(key, overlay: ring, order: 1) { overlay in
            guard let circle = overlay as? BMKCircle, let view = BMKCircleView(circle: circle) else { return nil }
            view.isClickable = false
            if dark {
                view.strokeColor = selected ? UIColor(red: 0.96, green: 0.73, blue: 0.38, alpha: 0.96)
                    : UIColor(red: 0.84, green: 0.69, blue: 0.48, alpha: 0.75)
            } else {
                view.strokeColor = selected ? UIColor(red: 0.69, green: 0.48, blue: 0.11, alpha: 0.91)
                    : UIColor(red: 0.56, green: 0.44, blue: 0.21, alpha: 0.65)
            }
            view.fillColor = UIColor(red: 0.93, green: 0.66, blue: 0.16, alpha: selected ? 0.095 : 0.035)
            view.lineWidth = selected ? 1.8 : 1.2
            return view
        }
    }
    static func remove(_ id: String, on map: PuntiviaMap?) throws {
        try map?.removeObject(id)
        try map?.removeObject(id + ".range")
    }

    /// Called only when vertices change, never from map movement or location callbacks.
    static func draft(_ points: [GeoPoint], kind: InspectorDrawing.Kind, active: Int?, radius: Double? = nil, on map: PuntiviaMap, accent: UIColor) throws {
        try clearDraft(on: map)
        guard kind != .point, !points.isEmpty else { return }
        if kind == .circle {
            if let radius { try map.putObject(draftID, .circle(points[0], radiusMeters: radius, fill: accent.withAlphaComponent(0.08), stroke: accent, width: 2), order: 9) }
            return
        }
        if points.count >= 2 { try map.putObject(draftID, .line(points, color: accent, width: 3), order: 9) }
        if kind == .polygon, points.count >= 3 {
            var closing = [points.last!, points[0]].map { CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude) }
            guard let line = BMKPolyline(coordinates: &closing, count: 2) else { throw LocationProblem("invalidGeometry", stage: "drawing") }
            try map.putProviderOverlay(draftID + ".closing", overlay: line, order: 8) { overlay in
                let view = BMKPolylineView(overlay: overlay)
                view?.strokeColor = accent.withAlphaComponent(0.65); view?.lineWidth = 2
                view?.lineDashType = kBMKLineDashTypeRectangle
                return view
            }
        }
        var annotations: [String: BMKPointAnnotation] = [:]
        for (index, point) in points.enumerated() {
            let item = BMKPointAnnotation(); item.coordinate = CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
            annotations[draftID + ".vertex.\(index)"] = item
        }
        try map.putProviderAnnotations(annotations) { id, annotation in
            guard let index = Int(id.split(separator: ".").last ?? "") else { return nil }
            let image = UIGraphicsImageRenderer(size: CGSize(width: 26, height: 26)).image { _ in
                let circle = UIBezierPath(ovalIn: CGRect(x: 2, y: 2, width: 22, height: 22))
                (index == active ? UIColor.pvDestructive : accent).setFill(); circle.fill()
                UIColor.white.setStroke(); circle.lineWidth = 2; circle.stroke()
                let title = String(index + 1) as NSString, font = UIFont.monospacedDigitSystemFont(ofSize: 11, weight: .semibold)
                let size = title.size(withAttributes: [.font: font])
                title.draw(at: CGPoint(x: (26 - size.width) / 2, y: (26 - size.height) / 2), withAttributes: [.font: font, .foregroundColor: UIColor.white])
            }
            let view = BMKAnnotationView(annotation: annotation, reuseIdentifier: "puntivia.geometry.vertex")
            view?.image = image; view?.canShowCallout = false; view?.layer.zPosition = 13
            return view
        }
    }

    static func clearDraft(on map: PuntiviaMap) throws {
        try map.removeObjects(map.objectIdentifiers.filter { $0 == draftID || $0.hasPrefix(draftID + ".") })
    }
}
