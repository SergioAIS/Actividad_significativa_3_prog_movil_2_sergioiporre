package com.example.actividad_significativa_3_prog_movil_2_sergioiporre;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity implements SensorEventListener {

    private static final String TAG = "LangBuddy";
    private static final int REQUEST_CODE_PERMISSIONS = 101;
    private static final String[] REQUIRED_PERMISSIONS = {
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION
    };

    // UI Components
    private PreviewView previewView;
    private TextView tvDetectedText;
    private TextView tvTranslatedText;
    private TextView tvLocation;
    private TextView tvLightStatus;
    private Button btnCapture;
    private Spinner spinnerTargetLanguage;
    private View lightWarningPanel;

    // Camera
    private ImageCapture imageCapture;
    private ExecutorService cameraExecutor;

    // ML Kit
    private TextRecognizer textRecognizer;
    private Translator translator;
    private String targetLanguage = TranslateLanguage.SPANISH;

    // Sensors
    private SensorManager sensorManager;
    private Sensor lightSensor;
    private static final float LIGHT_THRESHOLD = 50.0f;

    // Location
    private FusedLocationProviderClient fusedLocationClient;
    private String currentLocation = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        initializeViews();
        setupLanguageSpinner();
        initializeMLKit();
        initializeSensors();
        initializeLocation();

        cameraExecutor = Executors.newSingleThreadExecutor();

        if (allPermissionsGranted()) {
            startCamera();
            getCurrentLocation();
        } else {
            ActivityCompat.requestPermissions(this, REQUIRED_PERMISSIONS, REQUEST_CODE_PERMISSIONS);
        }

        btnCapture.setOnClickListener(v -> captureAndProcessImage());
    }

    private void initializeViews() {
        previewView = findViewById(R.id.previewView);
        tvDetectedText = findViewById(R.id.tvDetectedText);
        tvTranslatedText = findViewById(R.id.tvTranslatedText);
        tvLocation = findViewById(R.id.tvLocation);
        tvLightStatus = findViewById(R.id.tvLightStatus);
        btnCapture = findViewById(R.id.btnCapture);
        spinnerTargetLanguage = findViewById(R.id.spinnerTargetLanguage);
        lightWarningPanel = findViewById(R.id.lightWarningPanel);
    }

    private void setupLanguageSpinner() {
        String[] languages = {"Español", "English", "Français", "Deutsch", "Italiano", "Português"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, languages);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerTargetLanguage.setAdapter(adapter);

        spinnerTargetLanguage.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                switch (position) {
                    case 0: targetLanguage = TranslateLanguage.SPANISH; break;
                    case 1: targetLanguage = TranslateLanguage.ENGLISH; break;
                    case 2: targetLanguage = TranslateLanguage.FRENCH; break;
                    case 3: targetLanguage = TranslateLanguage.GERMAN; break;
                    case 4: targetLanguage = TranslateLanguage.ITALIAN; break;
                    case 5: targetLanguage = TranslateLanguage.PORTUGUESE; break;
                }
                initializeTranslator();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void initializeMLKit() {
        textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        initializeTranslator();
    }

    private void initializeTranslator() {
        if (translator != null) {
            translator.close();
        }

        TranslatorOptions options = new TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(targetLanguage)
                .build();
        translator = Translation.getClient(options);

        DownloadConditions conditions = new DownloadConditions.Builder()
                .requireWifi()
                .build();

        translator.downloadModelIfNeeded(conditions)
                .addOnSuccessListener(unused ->
                        Log.d(TAG, "Translation model downloaded"))
                .addOnFailureListener(e ->
                        Toast.makeText(this, "Error descargando modelo: " + e.getMessage(),
                                Toast.LENGTH_SHORT).show());
    }

    private void initializeSensors() {
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);

        if (lightSensor == null) {
            tvLightStatus.setText("⚠️ Sensor de luz no disponible");
            lightWarningPanel.setVisibility(View.GONE);
        }
    }

    private void initializeLocation() {
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
    }

    @SuppressLint("MissingPermission")
    private void getCurrentLocation() {
        if (!checkPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
            return;
        }

        fusedLocationClient.getLastLocation()
                .addOnSuccessListener(this, location -> {
                    if (location != null) {
                        getAddressFromLocation(location);
                    } else {
                        tvLocation.setText("📍 Ubicación no disponible");
                    }
                })
                .addOnFailureListener(e -> {
                    tvLocation.setText("📍 Error obteniendo ubicación");
                    Log.e(TAG, "Error getting location", e);
                });
    }

    private void getAddressFromLocation(Location location) {
        Geocoder geocoder = new Geocoder(this, Locale.getDefault());
        try {
            List<Address> addresses = geocoder.getFromLocation(
                    location.getLatitude(),
                    location.getLongitude(),
                    1
            );

            if (addresses != null && !addresses.isEmpty()) {
                Address address = addresses.get(0);
                String city = address.getLocality();
                String country = address.getCountryName();
                currentLocation = (city != null ? city : "") +
                        (city != null && country != null ? ", " : "") +
                        (country != null ? country : "");
                tvLocation.setText("📍 " + currentLocation);
            }
        } catch (IOException e) {
            Log.e(TAG, "Geocoder error", e);
            tvLocation.setText("📍 Lat: " + String.format("%.4f", location.getLatitude()) +
                    ", Lon: " + String.format("%.4f", location.getLongitude()));
        }
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture =
                ProcessCameraProvider.getInstance(this);

        cameraProviderFuture.addListener(() -> {
            try {
                ProcessCameraProvider cameraProvider = cameraProviderFuture.get();
                bindCameraUseCases(cameraProvider);
            } catch (ExecutionException | InterruptedException e) {
                Log.e(TAG, "Error starting camera", e);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void bindCameraUseCases(@NonNull ProcessCameraProvider cameraProvider) {
        Preview preview = new Preview.Builder().build();
        preview.setSurfaceProvider(previewView.getSurfaceProvider());

        imageCapture = new ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build();

        CameraSelector cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA;

        try {
            cameraProvider.unbindAll();
            cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageCapture);
        } catch (Exception e) {
            Log.e(TAG, "Error binding camera use cases", e);
        }
    }

    private void captureAndProcessImage() {
        if (imageCapture == null) return;

        btnCapture.setEnabled(false);
        tvDetectedText.setText("🔍 Procesando...");
        tvTranslatedText.setText("");

        imageCapture.takePicture(cameraExecutor, new ImageCapture.OnImageCapturedCallback() {
            @Override
            public void onCaptureSuccess(@NonNull ImageProxy imageProxy) {
                processImage(imageProxy);
            }

            @Override
            public void onError(@NonNull ImageCaptureException exception) {
                runOnUiThread(() -> {
                    Toast.makeText(MainActivity.this, "Error capturando imagen",
                            Toast.LENGTH_SHORT).show();
                    btnCapture.setEnabled(true);
                });
                Log.e(TAG, "Capture error", exception);
            }
        });
    }

    @SuppressLint("UnsafeOptInUsageError")
    private void processImage(ImageProxy imageProxy) {
        InputImage image = InputImage.fromMediaImage(
                imageProxy.getImage(),
                imageProxy.getImageInfo().getRotationDegrees()
        );

        textRecognizer.process(image)
                .addOnSuccessListener(this::handleTextRecognitionSuccess)
                .addOnFailureListener(e -> {
                    runOnUiThread(() -> {
                        tvDetectedText.setText("❌ Error detectando texto");
                        btnCapture.setEnabled(true);
                    });
                    Log.e(TAG, "Text recognition error", e);
                })
                .addOnCompleteListener(task -> imageProxy.close());
    }

    private void handleTextRecognitionSuccess(Text visionText) {
        String detectedText = visionText.getText();

        if (detectedText.isEmpty()) {
            runOnUiThread(() -> {
                tvDetectedText.setText("📝 No se detectó texto");
                tvTranslatedText.setText("");
                btnCapture.setEnabled(true);
            });
            return;
        }

        runOnUiThread(() -> {
            tvDetectedText.setText("📝 Texto detectado:\n" + detectedText);
            if (!currentLocation.isEmpty()) {
                tvLocation.setText("📍 Detectado en: " + currentLocation);
            }
        });

        translateText(detectedText);
    }

    private void translateText(String text) {
        translator.translate(text)
                .addOnSuccessListener(translatedText ->
                        runOnUiThread(() -> {
                            tvTranslatedText.setText("🌐 Traducción:\n" + translatedText);
                            btnCapture.setEnabled(true);
                        })
                )
                .addOnFailureListener(e -> {
                    runOnUiThread(() -> {
                        tvTranslatedText.setText("⚠️ Error traduciendo. Verifica tu conexión.");
                        btnCapture.setEnabled(true);
                    });
                    Log.e(TAG, "Translation error", e);
                });
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_LIGHT) {
            float lightLevel = event.values[0];

            if (lightLevel < LIGHT_THRESHOLD) {
                tvLightStatus.setText("⚠️ Poca luz detectada: " +
                        String.format("%.1f lux", lightLevel));
                lightWarningPanel.setVisibility(View.VISIBLE);
            } else {
                tvLightStatus.setText("✅ Buena iluminación: " +
                        String.format("%.1f lux", lightLevel));
                lightWarningPanel.setVisibility(View.GONE);
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // No action needed
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (lightSensor != null) {
            sensorManager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_NORMAL);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (lightSensor != null) {
            sensorManager.unregisterListener(this);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cameraExecutor.shutdown();
        if (textRecognizer != null) {
            textRecognizer.close();
        }
        if (translator != null) {
            translator.close();
        }
    }

    private boolean allPermissionsGranted() {
        for (String permission : REQUIRED_PERMISSIONS) {
            if (!checkPermission(permission)) {
                return false;
            }
        }
        return true;
    }

    private boolean checkPermission(String permission) {
        return ContextCompat.checkSelfPermission(this, permission) ==
                PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == REQUEST_CODE_PERMISSIONS) {
            if (allPermissionsGranted()) {
                startCamera();
                getCurrentLocation();
            } else {
                Toast.makeText(this,
                        "Permisos necesarios no concedidos",
                        Toast.LENGTH_SHORT).show();
                finish();
            }
        }
    }
}