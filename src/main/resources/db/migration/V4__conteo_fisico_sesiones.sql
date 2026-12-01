CREATE TABLE conteo_sesion (
    id           BIGSERIAL PRIMARY KEY,
    estado       VARCHAR(12) NOT NULL CHECK (estado IN ('ABIERTA', 'APLICADA', 'CANCELADA')),
    creado_por   BIGINT NOT NULL REFERENCES usuarios (id),
    creado_en    TIMESTAMPTZ NOT NULL,
    cerrado_en   TIMESTAMPTZ,
    aplicado_por BIGINT REFERENCES usuarios (id),
    CONSTRAINT ck_conteo_sesion_cierre CHECK (
        (estado = 'ABIERTA' AND cerrado_en IS NULL AND aplicado_por IS NULL)
        OR (estado = 'APLICADA' AND cerrado_en IS NOT NULL AND aplicado_por IS NOT NULL)
        OR (estado = 'CANCELADA' AND cerrado_en IS NOT NULL AND aplicado_por IS NULL)
    )
);

CREATE UNIQUE INDEX uq_conteo_sesion_abierta ON conteo_sesion (estado) WHERE estado = 'ABIERTA';
CREATE INDEX idx_conteo_sesion_creado_por ON conteo_sesion (creado_por);
CREATE INDEX idx_conteo_sesion_aplicado_por ON conteo_sesion (aplicado_por);

CREATE TABLE conteo_detalle (
    id               BIGSERIAL PRIMARY KEY,
    sesion_id        BIGINT NOT NULL REFERENCES conteo_sesion (id),
    producto_id      BIGINT NOT NULL REFERENCES productos (id),
    cantidad_contada INTEGER NOT NULL CHECK (cantidad_contada >= 0),
    stock_al_contar  INTEGER NOT NULL CHECK (stock_al_contar >= 0),
    contado_en       TIMESTAMPTZ NOT NULL,
    UNIQUE (sesion_id, producto_id)
);

CREATE INDEX idx_conteo_detalle_producto ON conteo_detalle (producto_id);
