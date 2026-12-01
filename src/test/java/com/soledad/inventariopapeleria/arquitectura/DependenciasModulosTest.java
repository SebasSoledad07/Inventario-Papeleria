package com.soledad.inventariopapeleria.arquitectura;

import com.soledad.inventariopapeleria.inventario.repositorio.StockRepository;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RestController;

class DependenciasModulosTest {

    private static final JavaClasses CLASES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.soledad.inventariopapeleria");

    @Test
    void productoNuncaDebeDependerDeInventarioOVenta() {
        ArchRule regla = ArchRuleDefinition.noClasses()
                .that().resideInAPackage("..producto..")
                .should().dependOnClassesThat().resideInAnyPackage("..inventario..", "..venta..")
                .allowEmptyShould(true);
        regla.check(CLASES);
    }

    @Test
    void ventaNoDebeModificarStockDirectamente() {
        ArchRule regla = ArchRuleDefinition.noClasses()
                .that().resideInAPackage("..venta..")
                .should().accessClassesThat().haveSimpleNameEndingWith("StockRepository")
                .allowEmptyShould(true);
        regla.check(CLASES);
    }

    @Test
    void reporteNoDebeUsarServiciosDeOtrosModulos() {
        ArchRule regla = ArchRuleDefinition.noClasses()
                .that().resideInAPackage("..reporte..")
                .and().haveSimpleNameNotEndingWith("ExportadorExcel")
                .and().haveSimpleNameNotEndingWith("ExportadorPdf")
                .and().resideOutsideOfPackage("..exportacion..")
                .should().dependOnClassesThat().resideInAnyPackage("..venta..servicio..", "..inventario..servicio..",
                        "..producto..servicio..", "..usuario..servicio..", "..configuracion..servicio..",
                        "..proveedor..servicio..", "..cliente..servicio..")
                .allowEmptyShould(true);
        regla.check(CLASES);
    }

    @Test
    void soloInventarioPuedeDependerDelRepositorioDeStock_RN20() {
        ArchRuleDefinition.noClasses()
                .that().resideOutsideOfPackage("..inventario..")
                .should().dependOnClassesThat().haveFullyQualifiedName(StockRepository.class.getName())
                .check(CLASES);
    }

    @Test
    void losControladoresNoRecibenNiDevuelvenTiposDeDominio() {
        ArchRuleDefinition.methods()
                .that().areDeclaredInClassesThat().areAnnotatedWith(RestController.class)
                .or().areDeclaredInClassesThat().areAnnotatedWith(Controller.class)
                .should(new ArchCondition<JavaMethod>("no usar tipos de dominio en la firma") {
                    @Override
                    public void check(JavaMethod metodo, ConditionEvents eventos) {
                        Stream.concat(Stream.of(metodo.getReturnType()), metodo.getParameterTypes().stream())
                                .flatMap(tipo -> tipo.getAllInvolvedRawTypes().stream())
                                .map(tipo -> tipo.getBaseComponentType())
                                .filter(tipo -> Stream.of(tipo.getPackageName().split("\\.")).anyMatch("dominio"::equals))
                                .distinct()
                                .forEach(tipo -> eventos.add(SimpleConditionEvent.violated(metodo,
                                        metodo.getFullName() + " usa " + tipo.getName() + " en su firma")));
                    }
                })
                .check(CLASES);
    }
}
