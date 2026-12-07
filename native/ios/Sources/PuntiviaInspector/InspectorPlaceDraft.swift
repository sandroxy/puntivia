import PuntiviaLocation
import SwiftUI

/// Each input owns its search and editing context. Dismissing the picker never commits its draft.
@MainActor final class InspectorPlaceDraft: ObservableObject {
    @Published var source = 0
    @Published var coordinate = ""
    @Published var system: CoordinateSystem
    var selectedID: String?
    var usesCurrentLocation = false
    let search: InspectorPlaceSearch
    init(owner: PuntiviaInspectorController, place: InspectorPlace?) {
        system = owner.runtime.coordinateSystem
        search = InspectorPlaceSearch(owner: owner)
        search.scope = 1
        if let place {
            selectedID = place.id
            if !place.name.isEmpty { search.term = place.name }
            else if let point = try? place.point() {
                source = 2; system = point.coordinateSystem
                coordinate = InspectorCoordinateText.format(point)
            }
        }
    }
}

extension PuntiviaInspectorController {
    func placeDraft(_ id: String, place: InspectorPlace?) -> InspectorPlaceDraft {
        if let value = placeDrafts[id] { return value }
        let value = InspectorPlaceDraft(owner: self, place: place)
        placeDrafts[id] = value
        return value
    }
    func swapPlaceDrafts(_ first: String, _ second: String) {
        let value = placeDrafts[first]
        placeDrafts[first] = placeDrafts[second]
        placeDrafts[second] = value
    }
    func resolvedPlace(_ id: String, fallback: InspectorPlace?) throws -> InspectorPlace? {
        guard placeDrafts[id]?.usesCurrentLocation == true else { return fallback }
        guard let value = mapScreen.currentPlace else {
            throw LocationProblem("missingCoordinate", stage: "currentPlace")
        }
        return value
    }
}
