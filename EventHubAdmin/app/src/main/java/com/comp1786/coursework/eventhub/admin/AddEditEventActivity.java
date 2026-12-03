package com.comp1786.coursework.eventhub.admin;

import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputLayout;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;

/**
 * The form for adding or editing an event, saved once the user confirms it on a review screen.
 */
public class AddEditEventActivity extends AppCompatActivity {

    /** Extra with the event to edit. */
    public static final String EXTRA_EVENT = "event";
    /** Result extra holding the ID of the saved event. */
    public static final String EXTRA_EVENT_ID = "event_id";

    private static final String STATE_TYPE = "type";
    private static final String STATE_STATUS = "status";
    private static final String STATE_DISCARD_SHOWN = "discard_shown";
    private static final String STATE_START_TIME = "start_time";
    private static final String STATE_END_TIME = "end_time";
    private static final String STATE_ORIGINAL_TEXTS = "original_texts";

    // The start list opens here, and the end list an hour later, until a start is chosen.
    private static final LocalTime DEFAULT_START_TIME = LocalTime.of(6, 0);
    private static final Duration DEFAULT_LENGTH = Duration.ofHours(1);
    private static final EventStatus DEFAULT_STATUS = EventStatus.UPCOMING;

    private MaterialToolbar toolbar;
    private View sheet;
    private TextInputLayout nameLayout;
    private TextInputLayout descriptionLayout;
    private TextInputLayout dateLayout;
    private TextInputLayout startTimeLayout;
    private TextInputLayout endTimeLayout;
    private TextInputLayout locationLayout;
    private TextInputLayout organizerLayout;
    private TextInputLayout contactEmailLayout;
    private TextInputLayout contactPhoneLayout;
    private TextInputLayout typeLayout;
    private TextInputLayout statusLayout;
    private EditText nameInput;
    private EditText descriptionInput;
    private EditText dateInput;
    private DropdownField startTimeInput;
    private DropdownField endTimeInput;
    private EditText locationInput;
    private MaterialAutoCompleteTextView organizerInput;
    private EditText contactEmailInput;
    private EditText contactPhoneInput;
    private DropdownField typeInput;
    private DropdownField statusInput;
    private Button continueButton;

    private EventDatabase database;
    @Nullable
    private Event eventToEdit;
    private EventType selectedType;
    private EventStatus selectedStatus = DEFAULT_STATUS;
    private LocalTime selectedStartTime;
    // What each field showed when the form opened, to tell whether anything changed.
    private String[] originalTexts;
    private AlertDialog discardDialog;
    // Set while the review screen opens, so a quick second tap does not open it twice.
    private boolean opening;

    private final ActivityResultLauncher<Intent> reviewLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), this::saveReviewedEvent);

    // Enabled only once a field changes, so an unchanged form keeps the system back animation.
    private final OnBackPressedCallback discardCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            showDiscardDialog();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_add_edit_event);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            int keyboard = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            // Above the keyboard when it shows, otherwise the sheet runs under the navigation bar.
            v.setPadding(bars.left, bars.top, bars.right, keyboard);
            sheet.setPadding(sheet.getPaddingLeft(), sheet.getPaddingTop(),
                    sheet.getPaddingRight(), getResources().getDimensionPixelSize(
                            R.dimen.screen_padding) + (keyboard > 0 ? 0 : bars.bottom));
            return insets;
        });

        bindViews();
        setSupportActionBar(toolbar);
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        getOnBackPressedDispatcher().addCallback(this, discardCallback);
        database = new EventDatabase(this);
        buildTypeMenu();
        buildTimeMenus();
        buildStatusMenu();
        // Saved organizers are suggested while typing, so one organizer keeps one spelling.
        organizerInput.setSimpleItems(database.getOrganizers().toArray(new String[0]));
        eventToEdit = getIntent().getSerializableExtra(EXTRA_EVENT, Event.class);
        if (eventToEdit != null) {
            setTitle(R.string.title_edit_event);
            if (savedInstanceState == null) {
                fillForm(eventToEdit);
            }
        }
        // The fields restore their text after onCreate, so the first texts are saved instead.
        originalTexts = savedInstanceState == null
                ? formTexts() : savedInstanceState.getStringArray(STATE_ORIGINAL_TEXTS);

        dateLayout.setEndIconOnClickListener(v -> showDatePicker());
        getSupportFragmentManager().setFragmentResultListener(DatePickerFragment.REQUEST_KEY,
                this, (key, result) -> setTextAtEnd(dateInput, EventDates.format(
                        result.getSerializable(DatePickerFragment.RESULT_DATE, LocalDate.class))));
        continueButton.setOnClickListener(v -> review());
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Reset here, as going back quickly resumes this screen without starting it again.
        opening = false;
    }

    @Override
    protected void onPostCreate(@Nullable Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        // Added after the views restore their text, so restoring is not treated as an edit.
        for (TextInputLayout layout : allLayouts()) {
            layout.getEditText().addTextChangedListener(new InputWatcher(layout));
        }
        showLength();
        discardCallback.setEnabled(hasChanges());
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (selectedType != null) {
            outState.putString(STATE_TYPE, selectedType.name());
        }
        outState.putString(STATE_STATUS, selectedStatus.name());
        outState.putString(STATE_START_TIME, textOf(startTimeInput));
        outState.putString(STATE_END_TIME, textOf(endTimeInput));
        outState.putStringArray(STATE_ORIGINAL_TEXTS, originalTexts);
        outState.putBoolean(STATE_DISCARD_SHOWN,
                discardDialog != null && discardDialog.isShowing());
    }

    @Override
    protected void onRestoreInstanceState(@NonNull Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        String type = savedInstanceState.getString(STATE_TYPE);
        if (type != null) {
            selectedType = EventType.valueOf(type);
            // Set without filtering, which would leave only this type in the menu.
            typeInput.setText(getString(selectedType.getLabelRes()), false);
        }
        selectedStatus = EventStatus.valueOf(savedInstanceState.getString(STATE_STATUS));
        statusInput.setText(getString(selectedStatus.getLabelRes()), false);
        // The times are set the same way, after the end list is rebuilt for the start.
        String start = savedInstanceState.getString(STATE_START_TIME, "");
        startTimeInput.setText(start, false);
        selectedStartTime = EventTimes.parse(start);
        buildEndMenu(selectedStartTime);
        endTimeInput.setText(savedInstanceState.getString(STATE_END_TIME, ""), false);
        if (savedInstanceState.getBoolean(STATE_DISCARD_SHOWN)) {
            showDiscardDialog();
        }
    }

    @Override
    protected void onDestroy() {
        if (discardDialog != null) {
            discardDialog.dismiss();
        }
        database.close();
        super.onDestroy();
    }

    private void bindViews() {
        toolbar = findViewById(R.id.toolbar);
        sheet = findViewById(R.id.sheet);
        nameLayout = findViewById(R.id.name_layout);
        descriptionLayout = findViewById(R.id.description_layout);
        dateLayout = findViewById(R.id.date_layout);
        startTimeLayout = findViewById(R.id.start_time_layout);
        endTimeLayout = findViewById(R.id.end_time_layout);
        locationLayout = findViewById(R.id.location_layout);
        organizerLayout = findViewById(R.id.organizer_layout);
        contactEmailLayout = findViewById(R.id.contact_email_layout);
        contactPhoneLayout = findViewById(R.id.contact_phone_layout);
        typeLayout = findViewById(R.id.type_layout);
        statusLayout = findViewById(R.id.status_layout);
        nameInput = findViewById(R.id.name_input);
        descriptionInput = findViewById(R.id.description_input);
        dateInput = findViewById(R.id.date_input);
        startTimeInput = findViewById(R.id.start_time_input);
        endTimeInput = findViewById(R.id.end_time_input);
        locationInput = findViewById(R.id.location_input);
        organizerInput = findViewById(R.id.organizer_input);
        contactEmailInput = findViewById(R.id.contact_email_input);
        contactPhoneInput = findViewById(R.id.contact_phone_input);
        typeInput = findViewById(R.id.type_input);
        statusInput = findViewById(R.id.status_input);
        continueButton = findViewById(R.id.continue_button);
    }

    /** Returns every field in the order of the form, so focus goes to the first error. */
    private TextInputLayout[] allLayouts() {
        return new TextInputLayout[] {nameLayout, descriptionLayout, dateLayout, startTimeLayout,
                endTimeLayout, locationLayout, organizerLayout, contactEmailLayout,
                contactPhoneLayout, typeLayout, statusLayout};
    }

    private void buildTypeMenu() {
        EventType[] types = EventType.values();
        String[] labels = new String[types.length];
        for (int i = 0; i < types.length; i++) {
            labels[i] = getString(types[i].getLabelRes());
        }
        // Simple items keep the full list after a type is picked.
        typeInput.setSimpleItems(labels);
        typeInput.setOnItemClickListener((parent, view, position, id) ->
                selectedType = types[position]);
    }

    private void buildStatusMenu() {
        EventStatus[] statuses = EventStatus.values();
        String[] labels = new String[statuses.length];
        for (int i = 0; i < statuses.length; i++) {
            labels[i] = getString(statuses[i].getLabelRes());
        }
        statusInput.setSimpleItems(labels);
        statusInput.setText(getString(DEFAULT_STATUS.getLabelRes()), false);
        statusInput.setOnItemClickListener((parent, view, position, id) ->
                selectedStatus = statuses[position]);
    }

    private void buildTimeMenus() {
        List<LocalTime> startTimes = EventTimes.allSlots();
        startTimeInput.setSimpleItems(EventTimes.format(startTimes));
        startTimeInput.setPreferredItem(EventTimes.format(DEFAULT_START_TIME));
        startTimeInput.setOnItemClickListener((parent, view, position, id) ->
                changeStartTime(startTimes.get(position)));
        buildEndMenu(null);
    }

    /** Offers end times after the start, past midnight too, or every time until one is chosen. */
    private void buildEndMenu(@Nullable LocalTime start) {
        LocalTime from = start != null ? start : DEFAULT_START_TIME;
        endTimeInput.setSimpleItems(EventTimes.format(
                start != null ? EventTimes.slotsAfter(start) : EventTimes.allSlots()));
        endTimeInput.setPreferredItem(EventTimes.format(from.plus(DEFAULT_LENGTH)));
    }

    /** Moves the end with a new start so the length stays, or sets it an hour later. */
    private void changeStartTime(LocalTime start) {
        LocalTime end = EventTimes.parse(textOf(endTimeInput));
        if (end != null && selectedStartTime != null) {
            end = start.plusMinutes(EventTimes.minutesBetween(selectedStartTime, end));
        } else if (end == null || end.equals(start)) {
            end = start.plus(DEFAULT_LENGTH);
        }
        selectedStartTime = start;
        buildEndMenu(start);
        endTimeInput.setText(EventTimes.format(end), false);
    }

    /** Fills the form with an event's values, so they can be edited. */
    private void fillForm(Event event) {
        nameInput.setText(event.getName());
        descriptionInput.setText(event.getDescription());
        dateInput.setText(EventDates.format(event.getDate()));
        selectedStartTime = event.getStartTime();
        startTimeInput.setText(EventTimes.format(selectedStartTime), false);
        buildEndMenu(selectedStartTime);
        endTimeInput.setText(EventTimes.format(event.getEndTime()), false);
        locationInput.setText(event.getLocation());
        organizerInput.setText(event.getOrganizer(), false);
        contactEmailInput.setText(event.getContactEmail());
        contactPhoneInput.setText(event.getContactPhone());
        selectedType = event.getType();
        typeInput.setText(getString(selectedType.getLabelRes()), false);
        selectedStatus = event.getStatus();
        statusInput.setText(getString(selectedStatus.getLabelRes()), false);
    }

    /** Opens the picker on the date typed so far, or on today if it is not a valid date. */
    private void showDatePicker() {
        // A quick second tap would otherwise open a second picker.
        if (getSupportFragmentManager().findFragmentByTag(DatePickerFragment.REQUEST_KEY) != null) {
            return;
        }
        EventValidator.Result<LocalDate> typed = EventValidator.validateDate(textOf(dateInput));
        LocalDate date = typed.isValid() ? typed.getValue() : LocalDate.now();
        DatePickerFragment.newInstance(date)
                .show(getSupportFragmentManager(), DatePickerFragment.REQUEST_KEY);
    }

    /** Returns the trimmed text of each field, in the order of allLayouts(). */
    private String[] formTexts() {
        TextInputLayout[] layouts = allLayouts();
        String[] texts = new String[layouts.length];
        for (int i = 0; i < layouts.length; i++) {
            texts[i] = textOf(layouts[i].getEditText()).trim();
        }
        return texts;
    }

    private boolean hasChanges() {
        return !Arrays.equals(formTexts(), originalTexts);
    }

    private void showDiscardDialog() {
        boolean editing = eventToEdit != null;
        discardDialog = new MaterialAlertDialogBuilder(this,
                R.style.ThemeOverlay_EventHubAdmin_DestructiveDialog)
                .setTitle(editing ? R.string.discard_changes_title : R.string.discard_title)
                .setMessage(editing ? R.string.discard_changes_message : R.string.discard_message)
                .setNegativeButton(R.string.button_keep_editing, null)
                .setPositiveButton(R.string.button_discard, (dialog, which) -> finish())
                .show();
    }

    /** Checks every field, then opens the event on the review screen if all are valid. */
    private void review() {
        if (opening) {
            return;
        }
        EventValidator.Result<String> name = EventValidator.validateText(textOf(nameInput));
        EventValidator.Result<LocalDate> date = EventValidator.validateDate(textOf(dateInput));
        EventValidator.Result<LocalTime> startTime =
                EventValidator.validateTime(textOf(startTimeInput));
        EventValidator.Result<LocalTime> endTime =
                EventValidator.validateEndTime(textOf(endTimeInput), startTime.getValue());
        EventValidator.Result<String> location =
                EventValidator.validateText(textOf(locationInput));
        EventValidator.Result<String> organizer =
                EventValidator.validateText(textOf(organizerInput));
        EventValidator.Result<String> contactEmail =
                EventValidator.validateEmail(textOf(contactEmailInput));
        EventValidator.Result<String> contactPhone =
                EventValidator.validatePhone(textOf(contactPhoneInput));
        EventValidator.Result<EventType> type = EventValidator.validateType(selectedType);
        LocalDateTime end = date.isValid() && startTime.isValid() && endTime.isValid()
                ? EventTimes.endOn(date.getValue(), startTime.getValue(), endTime.getValue())
                : null;
        EventValidator.Result<EventStatus> status =
                EventValidator.validateStatus(selectedStatus, end, LocalDateTime.now());

        nameLayout.setError(name.isValid() ? null : getString(R.string.error_name_required));
        dateLayout.setError(date.isValid() ? null : dateError(date.getReason()));
        startTimeLayout.setError(
                startTime.isValid() ? null : getString(R.string.error_start_time_required));
        endTimeLayout.setError(endTime.isValid() ? null : endTimeError(endTime.getReason()));
        locationLayout.setError(
                location.isValid() ? null : getString(R.string.error_location_required));
        organizerLayout.setError(
                organizer.isValid() ? null : getString(R.string.error_organizer_required));
        contactEmailLayout.setError(
                contactEmail.isValid() ? null : getString(R.string.error_email_format));
        contactPhoneLayout.setError(
                contactPhone.isValid() ? null : getString(R.string.error_phone_format));
        typeLayout.setError(type.isValid() ? null : getString(R.string.error_type_required));
        statusLayout.setError(status.isValid() ? null : statusError(status.getReason()));
        long id = eventToEdit == null ? Event.NO_ID : eventToEdit.getId();
        if (name.isValid() && date.isValid() && EventValidator.isDuplicate(
                name.getValue(), date.getValue(), id, database.getAllEvents())) {
            nameLayout.setError(getString(R.string.error_name_duplicate));
        }
        if (eventToEdit != null && startTime.isValid() && endTime.isValid()) {
            List<Session> sessions = database.getSessions(eventToEdit);
            if (!EventValidator.fitsSessions(
                    sessions, startTime.getValue(), endTime.getValue())) {
                endTimeLayout.setError(getString(R.string.error_end_time_sessions,
                        EventTimes.format(sessions.get(0).getStartTime()),
                        EventTimes.format(lastSessionEnd(sessions))));
            }
        }

        for (TextInputLayout layout : allLayouts()) {
            if (layout.getError() != null) {
                layout.getEditText().requestFocus();
                // A field that already has the focus would not scroll into view by itself.
                layout.requestRectangleOnScreen(
                        new Rect(0, 0, layout.getWidth(), layout.getHeight()));
                return;
            }
        }
        Event event = new Event(id, name.getValue(), date.getValue(), startTime.getValue(),
                endTime.getValue(), location.getValue(), organizer.getValue(), type.getValue(),
                status.getValue(), textOf(descriptionInput).trim(), contactEmail.getValue(),
                contactPhone.getValue());
        if (event.equals(eventToEdit)) {
            // Nothing changed, so there is nothing to save or confirm.
            finish();
            return;
        }
        opening = true;
        reviewLauncher.launch(new Intent(AddEditEventActivity.this, EventDetailsActivity.class)
                .putExtra(EventDetailsActivity.EXTRA_REVIEW_EVENT, event));
    }

    /** Saves the event once the user confirms it; Edit on the review screen comes back here. */
    private void saveReviewedEvent(ActivityResult result) {
        Intent data = result.getData();
        if (result.getResultCode() != RESULT_OK || data == null) {
            return;
        }
        // The event comes back with the result, so it survives the form being recreated.
        Event event = data.getSerializableExtra(EventDetailsActivity.EXTRA_REVIEW_EVENT,
                Event.class);
        long id = event.getId();
        if (id == Event.NO_ID) {
            id = database.insertEvent(event);
        } else {
            database.updateEvent(event);
        }
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_EVENT_ID, id));
        finish();
    }

    /** Returns when the last of the sessions ends, counted from the event's saved start. */
    private LocalTime lastSessionEnd(List<Session> sessions) {
        LocalTime from = eventToEdit.getStartTime();
        LocalTime last = sessions.get(0).getEndTime();
        for (Session session : sessions) {
            if (EventTimes.minutesBetween(from, session.getEndTime())
                    > EventTimes.minutesBetween(from, last)) {
                last = session.getEndTime();
            }
        }
        return last;
    }

    private String dateError(EventValidator.Reason reason) {
        switch (reason) {
            case WRONG_DATE_FORMAT:
                return getString(R.string.error_date_format);
            case NOT_A_REAL_DATE:
                return getString(R.string.error_date_not_real);
            case DATE_OUT_OF_RANGE:
                return getString(R.string.error_date_out_of_range,
                        EventDates.format(EventDates.MINIMUM),
                        EventDates.format(EventDates.MAXIMUM));
            case EMPTY:
            default:
                return getString(R.string.error_date_required);
        }
    }

    private String endTimeError(EventValidator.Reason reason) {
        switch (reason) {
            case END_SAME_AS_START:
                return getString(R.string.error_end_time_same);
            case EMPTY:
            default:
                return getString(R.string.error_end_time_required);
        }
    }

    private String statusError(EventValidator.Reason reason) {
        switch (reason) {
            case COMPLETED_BEFORE_END:
                return getString(R.string.error_status_not_ended);
            case UPCOMING_AFTER_END:
            default:
                return getString(R.string.error_status_ended);
        }
    }

    /** Shows how long the event lasts under the end time once both times are valid. */
    private void showLength() {
        EventValidator.Result<LocalTime> start =
                EventValidator.validateTime(textOf(startTimeInput));
        EventValidator.Result<LocalTime> end =
                EventValidator.validateEndTime(textOf(endTimeInput), start.getValue());
        if (!start.isValid() || !end.isValid()) {
            endTimeLayout.setHelperText(null);
            return;
        }
        String length = EventTimes.formatLength(getResources(), start.getValue(), end.getValue());
        endTimeLayout.setHelperText(EventTimes.endsNextDay(start.getValue(), end.getValue())
                ? getString(R.string.end_time_next_day, length) : length);
    }

    private static String textOf(EditText input) {
        return input.getText() == null ? "" : input.getText().toString();
    }

    private static void setTextAtEnd(EditText input, CharSequence text) {
        input.setText(text);
        input.setSelection(input.length());
    }

    /** Clears a field's error once the user edits it, and updates the event length. */
    private final class InputWatcher implements TextWatcher {

        private final TextInputLayout layout;
        private String textBefore = "";

        InputWatcher(TextInputLayout layout) {
            this.layout = layout;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            textBefore = s.toString();
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            // Some keyboards report changes that leave the text as it was.
            if (s.toString().equals(textBefore)) {
                return;
            }
            layout.setError(null);
            if (layout == dateLayout && TextUtils.equals(nameLayout.getError(),
                    getString(R.string.error_name_duplicate))) {
                // A name only clashes with an event on the same date.
                nameLayout.setError(null);
            }
            discardCallback.setEnabled(hasChanges());
            if (layout == dateLayout || layout == startTimeLayout || layout == endTimeLayout) {
                // The status rule depends on when the event ends.
                statusLayout.setError(null);
            }
            if (layout == startTimeLayout || layout == endTimeLayout) {
                showLength();
            }
        }
    }
}
