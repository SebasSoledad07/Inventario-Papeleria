-- RN-05, RN-48: un producto activo requiere un precio vigente.
ALTER TABLE productos
    ALTER COLUMN precio_venta DROP NOT NULL,
    ADD CONSTRAINT ck_producto_activo_con_precio
        CHECK (NOT activo OR (precio_venta IS NOT NULL AND precio_venta > 0));

-- RN-07: el primer precio se registra sin un precio anterior.
ALTER TABLE historial_precios
    ALTER COLUMN precio_anterior DROP NOT NULL;
