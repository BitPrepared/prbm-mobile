package it.bitprepared.prbm.mobile.activity

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.ClipData
import android.net.Uri
import android.os.Bundle
import android.text.util.Linkify
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import it.bitprepared.prbm.mobile.BuildConfig
import it.bitprepared.prbm.mobile.R
import it.bitprepared.prbm.mobile.databinding.AboutDialogBinding
import it.bitprepared.prbm.mobile.databinding.ActivityMainBinding
import kotlinx.coroutines.launch
import androidx.core.net.toUri

/**
 * Activity responsible for main menu visualization
 */
class MainActivity : AppCompatActivity() {

  private lateinit var binding: ActivityMainBinding
  private val viewModel: MainViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    binding = ActivityMainBinding.inflate(layoutInflater)
    setContentView(binding.root)
    val root = binding.root
    val initialPaddingLeft = root.paddingLeft
    val initialPaddingTop = root.paddingTop
    val initialPaddingRight = root.paddingRight
    val initialPaddingBottom = root.paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
      val systemBars = windowInsets.getInsets(
        WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
      )
      view.setPadding(
        initialPaddingLeft + systemBars.left,
        initialPaddingTop + systemBars.top,
        initialPaddingRight + systemBars.right,
        initialPaddingBottom + systemBars.bottom
      )
      windowInsets
    }

    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        viewModel.modelState.collect { (isUploading, progress, error) ->
          if (isUploading) {
            binding.progressCard.isVisible = true
          }
          binding.progressBar.setProgressCompat((progress * 100).toInt(), true)
          if (error != null) {
            binding.progressStatus.text = "Error: $error"
          } else {
            val progressPercent = (progress * 100).toInt()
            if (progressPercent < 100) {
              binding.progressStatus.text = "Caricamento in corso: ${progressPercent}%"
            } else {
              binding.progressStatus.text = "Caricamento completato!"
            }
          }
        }
      }
    }

    binding.btnNew.setOnClickListener {
      permissionsRequest.launch(necessaryPermissions)
    }
    binding.btnList.setOnClickListener {
      navigateToPrbmList()
    }
    binding.btnSyncro.setOnClickListener {
      viewModel.uploadPrbmJSONs(this@MainActivity)
    }
    binding.btnPrbmWeb.setOnClickListener {
      openPrbmWeb()
    }
    binding.btnAbout.setOnClickListener {
      showAboutDialog()
    }
  }

  private fun navigateToPrbmList() {
    startActivity(Intent(applicationContext, ListPrbmActivity::class.java))
  }

  private fun navigateToCreatePrbm() {
    startActivity(Intent(applicationContext, CreateEditPrbmActivity::class.java))
  }

  private val necessaryPermissions =
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
      arrayOf(
        Manifest.permission.CAMERA,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.ACCESS_FINE_LOCATION
      )
    } else {
      arrayOf(
        Manifest.permission.CAMERA,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.ACCESS_FINE_LOCATION
      )
    }

  private val permissionsRequest =
    registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
      if (!permissions.entries.any { !it.value }) {
        navigateToCreatePrbm()
      } else {
        showMissingPermissionDialog()
      }
    }

  private fun showMissingPermissionDialog() =
    MaterialAlertDialogBuilder(this)
      .setTitle("Permessi mancanti")
      .setMessage("Per poter creare un nuovo PRBM è prima necessario accettare tutti i permessi richiesti.")
      .setPositiveButton(R.string.ok) { _, _ -> }
      .create()
      .show()

  private fun openPrbmWeb() {
    startActivity(
      Intent(
        Intent.ACTION_VIEW,
        "https://prbmm.bitprepared.it".toUri()
      )
    )
  }

  private fun showAboutDialog() {
    val dialogBinding = AboutDialogBinding.inflate(layoutInflater)
    var logoTapCount = 0
    dialogBinding.logo.setOnClickListener {
      logoTapCount++
      if (logoTapCount == 10) {
        throw RuntimeException("Crashlytics test crash triggered from the About screen")
      }
    }
    dialogBinding.shareDebugLog.setOnClickListener {
      shareDebugLog()
    }
    Linkify.addLinks(dialogBinding.text, Linkify.WEB_URLS)
    Linkify.addLinks(dialogBinding.webtext, Linkify.WEB_URLS)
    dialogBinding.version.text = getString(R.string.version, BuildConfig.VERSION_NAME)
    MaterialAlertDialogBuilder(this)
      .setView(dialogBinding.root)
      .setPositiveButton(R.string.contact) { _, _ -> sendContactEmail() }
      .setNegativeButton(R.string.close) { dialog, _ -> dialog.dismiss() }
      .setNeutralButton(R.string.rate) { _, _ -> rateOnPlayStore() }
      .create()
      .show()
  }

  private fun shareDebugLog() {
    AttachmentDiagnostics.record(this, "diagnostics_share_requested", emptyList())
    AttachmentDiagnostics.uploadToCrashlytics(this)
    val logFile = AttachmentDiagnostics.logFile(this)
    val logUri = FileProvider.getUriForFile(
      this,
      "${BuildConfig.APPLICATION_ID}.provider",
      logFile
    )
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
      type = "text/plain"
      putExtra(Intent.EXTRA_SUBJECT, getString(R.string.share_debug_log_title))
      putExtra(Intent.EXTRA_STREAM, logUri)
      clipData = ClipData.newUri(contentResolver, getString(R.string.share_debug_log_title), logUri)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(Intent.createChooser(shareIntent, getString(R.string.share_debug_log)))
  }

  private fun sendContactEmail() {
    val emailIntent = Intent(Intent.ACTION_SEND)
    emailIntent.setType("plain/text")
    emailIntent.putExtra(Intent.EXTRA_EMAIL, arrayOf(getString(R.string.contact_email)))
    startActivity(Intent.createChooser(emailIntent, getString(R.string.sendmail)))
  }

  private fun rateOnPlayStore() {
    val appId = BuildConfig.APPLICATION_ID
    val marketIntent = Intent(Intent.ACTION_VIEW, "market://details?id=$appId".toUri())
    try {
      startActivity(marketIntent)
    } catch (_: ActivityNotFoundException) {
      val webIntent = Intent(
        Intent.ACTION_VIEW,
        "https://play.google.com/store/apps/details?id=$appId".toUri()
      )
      try {
        startActivity(webIntent)
      } catch (_: ActivityNotFoundException) {
        Snackbar.make(binding.root, R.string.store_unavailable, Snackbar.LENGTH_SHORT).show()
      }
    }
  }
}
