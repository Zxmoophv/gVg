package com.gv.gastos

import android.app.DatePickerDialog
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.gv.gastos.databinding.ActivityMainBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val scriptUrl =
        "https://script.google.com/macros/s/AKfycbzazNTNhwZNTV_mGN-HRaOM76ntWquGyJH0xVp_uc0sMPz84AW3ZXXxqkj7MEiG0R4y6w/exec"

    private val apiKey = "4456"

    private val client by lazy {
        OkHttpClient.Builder()
            .callTimeout(30, TimeUnit.SECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    // lista en memoria para las categorías (para el diálogo)
    private val categorias = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Por defecto seleccionamos Gasto o Ingreso (como tenías)
        binding.btnExpense.isChecked = true

        setupDefaultDate()
        setupDatePicker()
        setupCategoriaField()
        loadCategories()
        loadTotalsForCurrentMonth()

        binding.btnGuardar.setOnClickListener { onSaveClicked() }
    }

    // tipo según el toggle
    private fun getSelectedTipo(): String {
        return if (binding.btnIncome.isChecked) "Ingreso" else "Gasto"
    }

    private fun setupDefaultDate() {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        binding.editFecha.setText(dateFormat.format(Date()))
    }

    private fun setupDatePicker() {
        binding.editFecha.setOnClickListener {
            val cal = Calendar.getInstance()
            val dialog = DatePickerDialog(
                this,
                { _, y, m, d ->
                    val mm = (m + 1).toString().padStart(2, '0')
                    val dd = d.toString().padStart(2, '0')
                    binding.editFecha.setText("$y-$mm-$dd")
                },
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
            )
            dialog.show()
        }
    }

    /**
     * Configura el campo de categoría para que abra un diálogo
     * al tocar el TextInputEditText o el ícono de la derecha.
     */
    private fun setupCategoriaField() {
        val openDialog: () -> Unit = {
            if (categorias.isEmpty()) {
                Toast.makeText(this, "No hay categorías para mostrar", Toast.LENGTH_SHORT).show()
            } else {
                showCategoriaDialog()
            }
        }

        binding.editCategoria.setOnClickListener { openDialog() }
        binding.textInputLayoutCategoria.setEndIconOnClickListener { openDialog() }
    }

    private fun showCategoriaDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Selecciona una categoría")
            .setItems(categorias.toTypedArray()) { _, which ->
                binding.editCategoria.setText(categorias[which])
            }
            .show()
    }

    private fun onSaveClicked() {
        val tipo = getSelectedTipo()
        val categoria = binding.editCategoria.text?.toString()?.trim().orEmpty()
        val fecha = binding.editFecha.text.toString().trim()
        val montoStr = binding.editMonto.text.toString().trim()
        val detalle = binding.editDetalle.text.toString().trim()

        if (categoria.isEmpty() || montoStr.isEmpty()) {
            Toast.makeText(this, "Completa los campos requeridos", Toast.LENGTH_SHORT).show()
            return
        }

        val monto = try {
            BigDecimal(montoStr)
        } catch (_: Exception) {
            Toast.makeText(this, "Monto inválido", Toast.LENGTH_SHORT).show()
            return
        }

        binding.btnGuardar.isEnabled = false
        binding.btnGuardar.text = "Guardando…"

        lifecycleScope.launch(Dispatchers.IO) {
            val json = JSONObject().apply {
                put("tipo", tipo)
                put("categoria", categoria)
                put("fecha", fecha)
                put("monto", monto)
                put("detalle", detalle)
            }
            val media = "application/json; charset=utf-8".toMediaType()
            val body = json.toString().toRequestBody(media)

            val request = Request.Builder()
                .url("$scriptUrl?key=$apiKey")
                .post(body)
                .build()

            try {
                client.newCall(request).execute().use { resp ->
                    withContext(Dispatchers.Main) {
                        if (resp.isSuccessful) {
                            Toast.makeText(
                                this@MainActivity,
                                "Datos guardados correctamente",
                                Toast.LENGTH_SHORT
                            ).show()
                            clearFields()
                            loadTotalsForCurrentMonth()  // 👈 recargar totales
                        } else {
                            Toast.makeText(
                                this@MainActivity,
                                "Error: código ${resp.code}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        binding.btnGuardar.isEnabled = true
                        binding.btnGuardar.text = getString(R.string.save)
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MainActivity,
                        "Error de conexión: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                    binding.btnGuardar.isEnabled = true
                    binding.btnGuardar.text = getString(R.string.save)
                }
            }
        }
    }
    private fun loadTotalsForCurrentMonth() {
        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1 // Calendar: 0=enero → +1

        loadTotals(year, month)
    }

    private fun loadTotals(year: Int, month: Int) {
        val url = "$scriptUrl?action=getTotals&year=$year&month=$month&key=$apiKey"

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .build()

                client.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()

                    if (!resp.isSuccessful || body.isBlank()) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                this@MainActivity,
                                "Error obteniendo totales: ${resp.code}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        return@use
                    }

                    // Esperamos un JSON tipo: {"ingresos": 1000.5, "gastos": 500.25}
                    val obj = JSONObject(body)
                    val ingresos = obj.optDouble("ingresos", 0.0)
                    val gastos = obj.optDouble("gastos", 0.0)

                    withContext(Dispatchers.Main) {
                        binding.textTotalIncome.text =
                            "${"%,.0f".format(ingresos)}"
                        binding.textTotalExpense.text =
                            "${"%,.0f".format(gastos)}"
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MainActivity,
                        "Error de conexión al cargar totales: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun clearFields() {
//        binding.editCategoria.text?.clear() //igual por comodida
        binding.editMonto.text?.clear()
        binding.editDetalle.text?.clear()
        // La fecha la dejamos igual por comodidad
    }

    private fun loadCategories() {
        val url = "$scriptUrl?action=getCategories&key=$apiKey"
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .build()

                client.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()

                    val list = if (resp.isSuccessful && body.isNotBlank()) {
                        val arr = JSONArray(body)
                        MutableList(arr.length()) { i -> arr.getString(i) }
                    } else {
                        mutableListOf()
                    }

                    categorias.clear()
                    categorias.addAll(list)

                    withContext(Dispatchers.Main) {
                        if (categorias.isNotEmpty()) {
                            // opcional: poner la primera por defecto
                            if (binding.editCategoria.text.isNullOrBlank()) {
                                binding.editCategoria.setText(categorias.first())
                            }
                        } else {
                            binding.editCategoria.setText("")
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MainActivity,
                        "Error cargando categorías: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }
}
