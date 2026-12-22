package it.bitprepared.prbm.mobile.activity

import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.graphics.drawable.Drawable
import android.content.Intent
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.cardview.widget.CardView
import androidx.core.content.FileProvider
import androidx.core.view.get
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import it.bitprepared.prbm.mobile.R
import it.bitprepared.prbm.mobile.databinding.ActivityEntityBinding
import it.bitprepared.prbm.mobile.databinding.EditGenericFieldBinding
import it.bitprepared.prbm.mobile.model.PrbmEntityField
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalTime
import androidx.core.view.isEmpty
import com.google.android.material.snackbar.Snackbar


/**
 * Class responsible for visualizing and modifying a single PrbmEntity
 */
class EntityActivity : AppCompatActivity() {
  private lateinit var binding: ActivityEntityBinding
  private val viewModel: EntityViewModel by viewModels()

  private var latestUri: Uri? = null
  private var renderedImageUris: List<String>? = null
  private var keyboardInsetBottom = 0
  private var pendingKeyboardScroll: Runnable? = null
  private lateinit var pickMedia: ActivityResultLauncher<PickVisualMediaRequest>
  private lateinit var takePicture: ActivityResultLauncher<Uri>

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    binding = ActivityEntityBinding.inflate(layoutInflater)
    setContentView(binding.root)
    AttachmentDiagnostics.record(this, "entity_open", viewModel.modelState.value.imageUris)

    val initialScrollPaddingBottom = binding.entityScroll.paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(binding.entityScroll) { view, windowInsets ->
      val keyboardInsetBottom = windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom
      this.keyboardInsetBottom = keyboardInsetBottom
      view.setPadding(
        view.paddingLeft,
        view.paddingTop,
        view.paddingRight,
        initialScrollPaddingBottom + keyboardInsetBottom
      )
      pendingKeyboardScroll?.let(view::removeCallbacks)
      if (keyboardInsetBottom > 0) {
        val scrollWhenKeyboardSettles = Runnable { scrollFocusedInputAboveKeyboard() }
        pendingKeyboardScroll = scrollWhenKeyboardSettles
        view.postDelayed(scrollWhenKeyboardSettles, 120)
      } else {
        pendingKeyboardScroll = null
      }
      windowInsets
    }
    ViewCompat.requestApplyInsets(binding.entityScroll)

    trackInputForKeyboardScroll(binding.edtTitle)
    trackInputForKeyboardScroll(binding.edtDescription)

    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        viewModel.modelState.collect { state ->
          if (state.saveReady) {
            finish()
          } else {
            if (binding.topAppBar.title != state.typeDescription) {
              binding.topAppBar.title = state.typeDescription
            }
            if (binding.editTime.text.toString() != state.time) {
              binding.editTime.text = state.time
            }
            if (!binding.edtTitle.hasFocus()) binding.edtTitle.setTextIfDifferent(state.title)
            if (!binding.edtDescription.hasFocus()) binding.edtDescription.setTextIfDifferent(state.description)
            renderFields(state.fields, viewModel.currentFieldValues())
            binding.topAppBar.menu[0].isVisible = state.isEditing
            binding.topAppBar.setOnMenuItemClickListener { menuItem ->
              when (menuItem.itemId) {
                R.id.delete -> {
                  confirmDelete()
                  true
                }
                else -> false
              }
            }
            if (renderedImageUris != state.imageUris) {
              binding.linGallery.removeAllViews()
              state.imageUris.forEach { image ->
              val px8 = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 8F, this@EntityActivity.getResources().displayMetrics
              ).toInt()
              val px16 = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 16F, this@EntityActivity.getResources().displayMetrics
              ).toInt()
              val px80 = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 80F, this@EntityActivity.getResources().displayMetrics
              ).toInt()
              val cardView = CardView(this@EntityActivity).apply {
                radius = px8.toFloat()
                layoutParams = LinearLayout.LayoutParams(px80, px80).apply {
                  marginStart = px16
                }
              }
              val imageView = ImageView(this@EntityActivity).apply {
                layoutParams = ViewGroup.LayoutParams(
                  ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
              }
              cardView.setOnClickListener {
                MaterialAlertDialogBuilder(this@EntityActivity)
                  .setTitle("Rimuovere l'immagine?")
                  .setIcon(R.drawable.ic_delete)
                  .setMessage("Sei sicuro di voler cancellare questa immagine dall'osservazione?")
                  .setNegativeButton(R.string.abort) { dialog, _ -> dialog.dismiss() }
                  .setPositiveButton(R.string.delete) { _, _ -> viewModel.removeImage(image) }
                  .create()
                  .show()
              }
              cardView.addView(imageView)
              Glide.with(this@EntityActivity).load(image)
                .listener(object : RequestListener<Drawable> {
                  override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable>,
                    isFirstResource: Boolean
                  ): Boolean {
                    AttachmentDiagnostics.recordGlideFailure(
                      this@EntityActivity,
                      image,
                      e?.javaClass?.name ?: "unknown"
                    )
                    return false
                  }

                  override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: Target<Drawable>?,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                  ): Boolean = false
                })
                .apply(RequestOptions().override(80, 80).centerCrop()).into(imageView)
                binding.linGallery.addView(cardView)
              }
              renderedImageUris = state.imageUris.toList()
            }
          }
        }
      }
    }
    binding.edtTitle.addTextChangedListener(object : TextWatcher {
      override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
      override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
      override fun afterTextChanged(s: Editable?) {
        viewModel.updateTitle(s.toString())
      }
    })
    binding.edtDescription.addTextChangedListener(object : TextWatcher {
      override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
      override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
      override fun afterTextChanged(s: Editable?) {
        viewModel.updateDescription(s.toString())
      }
    })
    binding.editTime.setOnClickListener {
      val time = LocalTime.parse(binding.editTime.text.toString())
      val timePicker =
        MaterialTimePicker.Builder().setTimeFormat(TimeFormat.CLOCK_24H).setHour(time.hour)
          .setMinute(time.minute).setTitleText(R.string.pick_unit_time).build()
      timePicker.addOnPositiveButtonClickListener { _ ->
        viewModel.updateTime(timePicker.hour, timePicker.minute)
      }
      timePicker.show(supportFragmentManager, "timePicker")
    }
    binding.topAppBar.setNavigationOnClickListener {
      confirmExit()
    }
    binding.btnSaveEntity.setOnClickListener {
      AttachmentDiagnostics.record(this, "entity_save_requested", viewModel.modelState.value.imageUris)
      viewModel.saveEntity()
    }
    binding.cardCamera.setOnClickListener {
      takePicture()
    }
    binding.cardGallery.setOnClickListener {
      selectFromGallery()
    }

    pickMedia = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        val persisted = runCatching {
          contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION
          )
        }.isSuccess
        AttachmentDiagnostics.record(
          this@EntityActivity,
          if (persisted) "gallery_permission_persisted" else "gallery_permission_failed",
          listOf(uri.toString())
        )
        viewModel.addImage(uri.toString(), getFilenameFromUri(uri))
      }
    }
    takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { result ->
      if (result) {
        latestUri?.let { latestUri ->
          AttachmentDiagnostics.record(this@EntityActivity, "camera_capture_succeeded", listOf(latestUri.toString()))
          viewModel.addImage(latestUri.toString(), getFilenameFromUri(latestUri))
        } ?: run {
          Snackbar.make(binding.root, R.string.photo_error, Snackbar.LENGTH_SHORT).show()
        }
      } else {
        latestUri?.let {
          AttachmentDiagnostics.record(this@EntityActivity, "camera_capture_cancelled", listOf(it.toString()))
        }
      }
    }
  }

  private fun renderFields(
    fields: List<PrbmEntityField>,
    fieldValues: Map<String, String>
  ) {
    if (binding.linFree.isEmpty()) {
      fields.forEach { field ->
        val fieldBinding = EditGenericFieldBinding.inflate(layoutInflater, binding.linFree, false)
        fieldBinding.edtFieldGeneric.id = View.generateViewId()
        fieldBinding.textinputGeneric.hint = field.name
        fieldBinding.textinputGeneric.helperText = field.hint
        fieldBinding.edtFieldGeneric.inputType = if (field.type == "number") {
          // TODO This doesn't work, fix it
          InputType.TYPE_CLASS_NUMBER or InputType.TYPE_CLASS_TEXT
        } else {
          InputType.TYPE_CLASS_TEXT
        }
        binding.linFree.addView(fieldBinding.root)
        trackInputForKeyboardScroll(fieldBinding.edtFieldGeneric)
        fieldBinding.edtFieldGeneric.setText(fieldValues.getOrDefault(field.name, ""))
        fieldBinding.edtFieldGeneric.addTextChangedListener(object : TextWatcher {
          override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
          override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
          override fun afterTextChanged(s: Editable?) {
            viewModel.updateFieldValue(field.name, s.toString())
          }
        })
      }
    }
  }

  private fun trackInputForKeyboardScroll(editText: android.widget.EditText) {
    editText.setOnFocusChangeListener { view, hasFocus ->
      if (hasFocus && keyboardInsetBottom > 0) {
        binding.entityScroll.post { scrollFocusedInputAboveKeyboard() }
      }
    }
  }

  private fun scrollFocusedInputAboveKeyboard() {
    if (keyboardInsetBottom <= 0) return
    val scrollView = binding.entityScroll
    val focusedInput = scrollView.findFocus() as? android.widget.EditText ?: return
    var inputContainer: View = focusedInput
    var ancestor = inputContainer.parent
    while (ancestor is View) {
      if (ancestor is TextInputLayout) {
        inputContainer = ancestor
        break
      }
      ancestor = ancestor.parent
    }
    val scrollLocation = IntArray(2)
    val containerLocation = IntArray(2)
    scrollView.getLocationInWindow(scrollLocation)
    inputContainer.getLocationInWindow(containerLocation)
    val inputContainerBottom = containerLocation[1] + inputContainer.height - scrollLocation[1]
    val keyboardTop = scrollView.height - keyboardInsetBottom
    val margin = (8 * resources.displayMetrics.density).toInt()
    val scrollDistance = inputContainerBottom - keyboardTop + margin
    if (scrollDistance > 0) scrollView.smoothScrollBy(0, scrollDistance)
  }

  private fun confirmExit() =
    MaterialAlertDialogBuilder(this).setTitle(R.string.confirmation).setIcon(R.drawable.ic_alert)
      .setMessage(R.string.are_you_sure)
      .setPositiveButton(getString(R.string.exit_without_save)) { _, _ ->
        finish()
      }.setNegativeButton(R.string.abort) { _, _ -> }.create().show()

  private fun confirmDelete() =
    MaterialAlertDialogBuilder(this).setTitle(R.string.confirm_delete).setIcon(R.drawable.ic_delete)
      .setMessage(R.string.are_you_sure_delete_entity)
      .setPositiveButton(getString(R.string.delete)) { _, _ ->
        viewModel.deleteEntity()
      }.setNegativeButton(R.string.abort) { _, _ -> }.create().show()

  private fun getNewImageFilename() = "prbm_${System.currentTimeMillis()}.jpg"

  private fun getNewImageUri(): Uri =
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
      getNewImageUriWithFileProvider()
    } else {
      getNewImageUriWithFileUri()
    }

  private fun getNewImageUriWithFileProvider(): Uri {
    val tempImagesDir = File(
      applicationContext.filesDir, //this function gets the external cache dir
      "prbmm_images"
    ) //gets the directory for the temporary images dir
    tempImagesDir.mkdir() //Create the temp_images dir
    val tempImage = File(
      tempImagesDir, //prefix the new abstract path with the temporary images dir path
      getNewImageFilename()
    ) //gets the abstract temp_image file name

    return FileProvider.getUriForFile(
      applicationContext,
      "it.bitprepared.prbm.mobile.provider",
      tempImage
    )
  }

  private fun getNewImageUriWithFileUri(): Uri {
    val fileName = getNewImageFilename()
    val root = Environment.getExternalStorageDirectory()
    val imagesFolder = File(root, "prbm_images").apply {
      mkdirs()
    }
    return Uri.fromFile(File(imagesFolder, fileName))
  }

  private fun takePicture() {
    latestUri = getNewImageUri()
    takePicture.launch(latestUri)
  }

  private fun selectFromGallery() {
    pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
  }

  private fun getFilenameFromUri(uri: Uri): String? =
    if (uri.lastPathSegment != null && uri.lastPathSegment!!.endsWith(".jpg")) {
      uri.lastPathSegment
    } else {
      getNewImageFilename()
    }
}
