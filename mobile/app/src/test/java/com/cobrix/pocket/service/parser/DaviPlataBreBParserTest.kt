package com.cobrix.pocket.service.parser

import com.cobrix.pocket.data.model.BankCode
import org.junit.Assert.*
import org.junit.Test

class DaviPlataBreBParserTest {

    private val parser = DaviPlataParser()

    @Test
    fun `detecta ingreso Bre-B hacia DaviPlata sin monto como pendiente`() {
        val pkg = "com.davivienda.daviplataapp"
        val title = "DaviPlata"
        val text = "Transaccion exitosa: Recibiste Plata de otra entidad usando Llaves, consulta el detalle de tus movimientos desde el app DaviPlata."

        assertTrue("DaviPlataParser debe manejar notificación Bre-B sin monto", parser.canHandle(pkg, title, text))

        val parsed = parser.parse(pkg, title, text, 1700000001234L)
        assertNotNull("Debe retornar ParsedPayment con isAmountPending=true", parsed)
        assertEquals(BankCode.CO_DAVIPLATA, parsed!!.bancoCodigo)
        assertEquals("Bre-B / DaviPlata", parsed.bancoEmisor)
        assertEquals(0.0, parsed.monto, 0.001)
        assertTrue("isAmountPending debe ser true", parsed.isAmountPending)
        assertFalse("isOutgoing debe ser false", parsed.isOutgoing)
    }

    @Test
    fun `detecta ingreso DaviPlata a DaviPlata con monto`() {
        val pkg = "com.davivienda.daviplataapp"
        val title = "DaviPlata"
        val text = "Recibiste $35.000 de MARIA LOPEZ en tu DaviPlata."

        assertTrue(parser.canHandle(pkg, title, text))
        val parsed = parser.parse(pkg, title, text, 1700000005678L)
        assertNotNull(parsed)
        assertEquals(35000.0, parsed!!.monto, 0.01)
        assertFalse(parsed.isAmountPending)
        assertFalse(parsed.isOutgoing)
    }

    @Test
    fun `detecta salida DaviPlata con monto como egreso`() {
        val pkg = "com.davivienda.daviplataapp"
        val title = "DaviPlata"
        val text = "Pasaste $50.000 a CARLOS PEREZ desde tu DaviPlata."

        assertTrue("Debe manejar salida de DaviPlata", parser.canHandle(pkg, title, text))
        val parsed = parser.parse(pkg, title, text, 1700000009999L)
        assertNotNull(parsed)
        assertEquals(50000.0, parsed!!.monto, 0.01)
        assertTrue("isOutgoing debe ser true", parsed.isOutgoing)
        assertFalse(parsed.isAmountPending)
    }
}
