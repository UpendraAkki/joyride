package com.phoneuse.agent

import com.phoneuse.phone.Declared

/**
 * The agent's tool modules, in the order their tools appear in the model's tool list. That list is part of the
 * prompt and its cache (pinned by ToolSpecsPinTest), so reordering it costs every user a cold cache: add a new
 * module just above the connectors, which change per run anyway. A module that needs the phone itself takes
 * [ToolDeps.context], which is null in unit tests, e.g. `d.context?.let { DeviceInfoModule(BatteryProvider.of(it)) }`.
 *
 * Every confirmation a module asks goes through [ToolDeps.confirming], so Settings "Confirmations" applies to all of
 * them (see [ConfirmPolicy]); [ToolDeps.gate] is only for questions and handing the phone to the user.
 */
internal object ToolRegistry {
    fun modules(d: ToolDeps): List<ToolModule> {
        val phone = PhoneModule(
            d.phone, d.device, d.confirming, d.runTainted, d.historyTainted,
            asks = d.confirming, userAskedCall = d.userAskedCall, userAskedAlarm = d.userAskedAlarm, userAskedTimer = d.userAskedTimer,
        )
        return listOfNotNull(
            d.screen,
            // Left out where the build does not ask for all files (unit tests have no context and keep it).
            FileModule(d.files, d.confirming).takeIf { d.context == null || Declared.files(d.context) },
            UserModule(d.gate),
            MemoryModule(d.memory, d.confirming) { d.historyTainted || d.runTainted() },
            phone,
            RoutineModule(d.routines),
            // show_card measures a places card from this run's get_location fix; its pins need a tool result.
            ReplyModule(lastLocation = { phone.lastLocation }, sawCoordinates = d.sawCoordinates),
            MessagingModule(d.messaging, d.confirming, d.userFixedSend, d.userAskedDelete),
            PlanModule(),
            ControlsModule(d.phone?.controls),
            PeopleModule(d.phone?.callLog, d.phone?.contactAdder, d.confirming, d.userGaveContact),
            StepNoteModule(),
            ConnectorModule(d.connectors, d.confirming),
        )
    }
}
