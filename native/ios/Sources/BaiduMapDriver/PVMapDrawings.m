#import "PVMapDrawings.h"

@interface PVDrawing : NSObject
@property(nonatomic, strong) id item;
@property(nonatomic, copy) NSString *identifier;
@property(nonatomic, strong) UIColor *fill, *stroke;
@property(nonatomic) CGFloat width;
@property(nonatomic) NSInteger order;
@property(nonatomic, copy) BMKOverlayView * (^renderer)(id<BMKOverlay>);
@end
@implementation PVDrawing
@end

@interface PVMapDrawings ()
@property(nonatomic, weak) BMKMapView *surface;
@property(nonatomic) NSMutableDictionary<NSString *, PVDrawing *> *drawings;
@property(nonatomic) NSMapTable<id, PVDrawing *> *items;
@end

@implementation PVMapDrawings
- (instancetype)initWithSurface:(BMKMapView *)surface {
    if ((self = [super init])) {
        _surface = surface;
        _drawings = [NSMutableDictionary dictionary];
        _items = [NSMapTable strongToStrongObjectsMapTable];
    }
    return self;
}
- (BOOL)put:(NSString *)identifier kind:(NSString *)kind coordinates:(const CLLocationCoordinate2D *)points count:(NSUInteger)count
       text:(NSString *)text fill:(UIColor *)fill stroke:(UIColor *)stroke width:(CGFloat)width radius:(double)radius order:(NSInteger)order {
    if (!identifier.length || !count) return NO;
    CLLocationCoordinate2D *coordinates = (CLLocationCoordinate2D *)points;
    id item;
    if ([kind isEqual:@"marker"]) {
        BMKPointAnnotation *pin = [BMKPointAnnotation new];
        pin.coordinate = points[0];
        pin.title = text;
        item = pin;
    } else if ([kind isEqual:@"line"] && count >= 2) item = [BMKPolyline polylineWithCoordinates:coordinates count:count];
    else if ([kind isEqual:@"polygon"] && count >= 3) item = [BMKPolygon polygonWithCoordinates:coordinates count:count];
    else if ([kind isEqual:@"circle"] && radius > 0) item = [BMKCircle circleWithCenterCoordinate:points[0] radius:radius];
    else if ([kind isEqual:@"arc"] && count == 3) item = [BMKArcline arclineWithCoordinates:coordinates];
    else if ([kind isEqual:@"text"] && text.length) item = [BMKText textWithCenterCoordinate:points[0] text:text];
    if (!item) return NO;
    [self remove:identifier];
    PVDrawing *drawing = [PVDrawing new];
    drawing.identifier = identifier; drawing.item = item;
    drawing.fill = fill; drawing.stroke = stroke; drawing.width = width; drawing.order = order;
    return [self install:drawing];
}
- (BOOL)putProviderOverlay:(NSString *)identifier overlay:(id<BMKOverlay>)overlay order:(NSInteger)order
                  renderer:(BMKOverlayView * (^)(id<BMKOverlay>))renderer {
    if (!identifier.length || !overlay || !renderer) return NO;
    PVDrawing *existing = [self.items objectForKey:overlay];
    if (existing && ![existing.identifier isEqual:identifier]) return NO;
    PVDrawing *drawing = [PVDrawing new];
    drawing.identifier = identifier; drawing.item = overlay; drawing.order = order; drawing.renderer = renderer;
    [self remove:identifier];
    return [self install:drawing];
}
- (BOOL)install:(PVDrawing *)drawing {
    id item = drawing.item;
    NSInteger order = drawing.order;
    self.drawings[drawing.identifier] = drawing;
    [self.items setObject:drawing forKey:item];
    if ([item isKindOfClass:BMKPointAnnotation.class]) {
        [self.surface addAnnotation:item];
    } else {
        NSArray *existing = self.surface.overlays ?: @[];
        NSUInteger index = [existing indexOfObjectPassingTest:^BOOL(id value, NSUInteger i, BOOL *stop) {
            PVDrawing *draw = [self.items objectForKey:value];
            return draw && draw.order > order;
        }];
        if (index == NSNotFound) [self.surface addOverlay:item];
        else [self.surface insertOverlay:item atIndex:index];
    }
    return YES;
}
- (BOOL)remove:(NSString *)identifier {
    PVDrawing *drawing = self.drawings[identifier];
    if (!drawing) return NO;
    [self.items removeObjectForKey:drawing.item];
    [self.drawings removeObjectForKey:identifier];
    if ([drawing.item isKindOfClass:BMKPointAnnotation.class]) [self.surface removeAnnotation:drawing.item];
    else [self.surface removeOverlay:drawing.item];
    return YES;
}
- (void)clear { for (NSString *identifier in self.drawings.allKeys) [self remove:identifier]; }
- (NSArray *)identifiers { return self.drawings.allKeys; }
- (NSString *)identifierForItem:(id)item { return [self.items objectForKey:item].identifier; }
- (BMKAnnotationView *)viewForAnnotation:(id<BMKAnnotation>)annotation {
    PVDrawing *drawing = [self.items objectForKey:annotation];
    if (!drawing) return nil;
    BMKPinAnnotationView *pin = [[BMKPinAnnotationView alloc] initWithAnnotation:annotation reuseIdentifier:@"puntivia-feature"];
    pin.canShowCallout = YES;
    pin.layer.zPosition = drawing.order;
    return pin;
}
- (BMKOverlayView *)viewForOverlay:(id<BMKOverlay>)overlay {
    PVDrawing *drawing = [self.items objectForKey:overlay];
    if (!drawing) return nil;
    if (drawing.renderer) return drawing.renderer(overlay);
    BMKGeometryView *shape = nil;
    if ([overlay isKindOfClass:BMKPolyline.class]) {
        BMKPolylineView *line = [[BMKPolylineView alloc] initWithPolyline:(BMKPolyline *)overlay]; line.isClickable = YES; shape = line;
    } else if ([overlay isKindOfClass:BMKPolygon.class]) {
        BMKPolygonView *polygon = [[BMKPolygonView alloc] initWithPolygon:(BMKPolygon *)overlay]; polygon.isClickable = YES; shape = polygon;
    } else if ([overlay isKindOfClass:BMKCircle.class]) {
        BMKCircleView *circle = [[BMKCircleView alloc] initWithCircle:(BMKCircle *)overlay]; circle.isClickable = YES; shape = circle;
    } else if ([overlay isKindOfClass:BMKArcline.class]) {
        BMKArclineView *arc = [[BMKArclineView alloc] initWithArcline:(BMKArcline *)overlay]; arc.isClickable = YES; shape = arc;
    } else if ([overlay isKindOfClass:BMKText.class]) {
        BMKTextView *text = [[BMKTextView alloc] initWithTextOverlay:(BMKText *)overlay];
        text.fontSize = (int)round(drawing.width); text.textColor = drawing.stroke; text.isClickable = YES;
        return text;
    }
    shape.strokeColor = drawing.stroke;
    shape.fillColor = drawing.fill;
    shape.lineWidth = drawing.width;
    return shape;
}
@end
