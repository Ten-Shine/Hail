package com.aistra.hail.ui.home

import android.content.DialogInterface
import android.os.Bundle
import android.text.InputType
import android.view.*
import android.widget.EditText
import android.widget.ArrayAdapter
import android.widget.ListView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.widget.SearchView
import androidx.core.view.MenuHost
import androidx.core.view.MenuProvider
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aistra.hail.HailApp.Companion.app
import com.aistra.hail.R
import com.aistra.hail.app.AppInfo
import com.aistra.hail.app.AppManager
import com.aistra.hail.app.HailApi
import com.aistra.hail.app.HailApi.addTag
import com.aistra.hail.app.HailData
import com.aistra.hail.databinding.DialogInputBinding
import com.aistra.hail.databinding.DialogTabsBinding
import com.aistra.hail.databinding.FragmentPagerBinding
import com.aistra.hail.extensions.*
import com.aistra.hail.ui.common.TabsAdapter
import com.aistra.hail.ui.main.MainFragment
import com.aistra.hail.utils.*
import com.aistra.hail.work.HWork
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.tabs.TabLayout
import com.mupceet.dragmultiselect.DragMultiSelectHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

class PagerFragment : MainFragment(), PagerAdapter.OnItemClickListener,
    PagerAdapter.OnItemLongClickListener,
    MenuProvider {
    private var query: String = String()
    private var _binding: FragmentPagerBinding? = null
    private val binding get() = _binding!!
    private lateinit var pagerAdapter: PagerAdapter
    private var multiselect: Boolean
        set(value) {
            onBackPressedCallback.isEnabled = value
            (parentFragment as HomeFragment).multiselect = value
        }
        get() = (parentFragment as HomeFragment).multiselect
    private val selectedList get() = (parentFragment as HomeFragment).selectedList
    private val tabs: TabLayout get() = (parentFragment as HomeFragment).binding.tabs
    private val pager get() = (parentFragment as HomeFragment).binding.pager
    private val adapter get() = (parentFragment as HomeFragment).binding.pager.adapter as HomeAdapter
    private val tag: Pair<String, Int> get() = HailData.tags[tabs.selectedTabPosition]
    private val onBackPressedCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            deselect()
        }
    }
    private lateinit var dragMultiSelectHelper: DragMultiSelectHelper

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        val menuHost = requireActivity() as MenuHost
        menuHost.addMenuProvider(this, viewLifecycleOwner, Lifecycle.State.RESUMED)
        _binding = FragmentPagerBinding.inflate(inflater, container, false)
        pagerAdapter = PagerAdapter(selectedList).apply {
            onItemClickListener = this@PagerFragment
            onItemLongClickListener = this@PagerFragment
        }
        binding.recyclerView.run {
            layoutManager = GridLayoutManager(
                activity, resources.getInteger(
                    if (HailData.compactIcon) R.integer.home_span_compact else R.integer.home_span
                )
            )
            adapter = pagerAdapter
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    super.onScrollStateChanged(recyclerView, newState)
                    when (newState) {
                        RecyclerView.SCROLL_STATE_DRAGGING -> {
                            if (selectedList.isNotEmpty()) {
                                BottomSheetBehavior.from(activity.bottomSheet).state =
                                    BottomSheetBehavior.STATE_COLLAPSED
                            }
                        }
                    }
                }
            })
            applyDefaultInsetter { paddingRelative(isRtl, bottom = true) }



            val dragMultiSelectHelperCallback = object : DragMultiSelectHelper.Callback() {
                override fun onSelectChange(position: Int, isSelected: Boolean): Boolean {
                    if (isSelected) {
                        if (pagerAdapter.currentList[position] !in selectedList)
                            selectedList.add(pagerAdapter.currentList[position])
                    } else {
                        selectedList.remove(pagerAdapter.currentList[position])
                    }
                    pagerAdapter.notifyItemChanged(position, 0)
                    updateBottomSheet()
                    updateBarTitle()
                    return true
                }

                override fun onSelectStart(start: Int) {
                    super.onSelectStart(start)
                    pager.isUserInputEnabled = false
                    BottomSheetBehavior.from(activity.bottomSheet).state =
                        BottomSheetBehavior.STATE_COLLAPSED
                }

                override fun onSelectEnd(end: Int) {
                    super.onSelectEnd(end)
                    pager.isUserInputEnabled = true
                    binding.refresh.isEnabled = true
                    BottomSheetBehavior.from(activity.bottomSheet).state =
                        BottomSheetBehavior.STATE_EXPANDED
                }
            }

            dragMultiSelectHelper = DragMultiSelectHelper(dragMultiSelectHelperCallback)
//                .setEdgeType(DragMultiSelectHelper.EdgeType.INSIDE_EXTEND) // 设置是否允许在列表之外继续滚动，默认允许
//                .setRelativeHotspotEdges(0.2f) // 滚动区高度为列表的 1/5
//                .setMaximumHotspotEdges(Float.MAX_VALUE) // 滚动区高度绝对值不作限制
//                .setRelativeVelocity(0.4f) // 最大滚动速度为每秒 100% 的列表高度
////                .setMaximumVelocity(dp2px(1575)) // 最大滚动速度最多为每秒 1575 dp
////                .setMinimumVelocity(dp2px(315)) // 最大滚动速度最少为每秒 315 dp
//                .setAutoEnterSlideState(false) // 设置自动进入滑动选择模式，默认不自动进入
//                .setAllowDragInSlideState(false) // 设置在滑动选择模式下允许长按拖动选择，默认不允许
//                .setSlideArea(0, 0) // 滑动选择模式下指定的滑动区域 start~end
            dragMultiSelectHelper.attachToRecyclerView(this)
        }

        binding.refresh.apply {
            setOnRefreshListener {
                updateCurrentList()
                binding.refresh.isRefreshing = false
            }
            applyDefaultInsetter { marginRelative(isRtl, start = !isLandscape, end = true) }
        }
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner, onBackPressedCallback
        )
        return binding.root
    }

    override fun onResume() {
        super.onResume()
        updateCurrentList()
        updateBarTitle()
        activity.appbar.setLiftOnScrollTargetView(binding.recyclerView)
        tabs.getTabAt(tabs.selectedTabPosition)?.view?.setOnLongClickListener {
            if (isResumed) showChangeTagDialog()
            true
        }
        activity.fab.setOnClickListener {
            if (multiselect) {
                setListFrozen(true, selectedList, false)
                deselect()
            } else {
                setListFrozen(true, pagerAdapter.currentList.filterNot { it.whitelisted })
            }
        }
        activity.fab.setOnLongClickListener {
            setListFrozen(true)
            true
        }
    }

    private fun updateCurrentList() = HailData.checkedList.filter {
        if (query.isEmpty()) tag.second in it.tagIdList
        else ((HailData.nineKeySearch && NineKeySearch.search(
            query, it.packageName, it.name.toString()
        )) || FuzzySearch.search(it.packageName, query) || FuzzySearch.search(
            it.name.toString(), query
        ) || PinyinSearch.searchPinyinAll(it.name.toString(), query))
    }.sortedWith(NameComparator).let {
        binding.empty.isVisible = it.isEmpty()
        pagerAdapter.submitList(it)
        app.setAutoFreezeService()
    }

    private fun updateBarTitle() {
        activity.supportActionBar?.title =
            if (multiselect) getString(R.string.msg_selected, selectedList.size.toString())
            else getString(R.string.app_name)
    }

    private fun updateBottomSheet() {
        val bottomSheet = activity.bottomSheet
        val bottomSheetBehavior = BottomSheetBehavior.from(bottomSheet)

        if (!multiselect) {
            bottomSheetBehavior.state = BottomSheetBehavior.STATE_HIDDEN
            return
        }

        val actions: Array<String>
        if (selectedList.size == 1) {
            val info = selectedList[0]
            val pkg = info.packageName
            val frozen = AppManager.isAppFrozen(pkg)
            actions = resources.getStringArray(R.array.home_action_entries).filter {
                (it != getString(R.string.action_freeze) || !frozen) && (it != getString(R.string.action_unfreeze) || frozen) && (it != getString(
                    R.string.action_pin
                ) || !info.pinned) && (it != getString(R.string.action_unpin) || info.pinned) && (it != getString(
                    R.string.action_whitelist
                ) || !info.whitelisted) && (it != getString(R.string.action_remove_whitelist) || info.whitelisted) && (it != getString(
                    R.string.action_unfreeze_remove_home
                ) || frozen)
            }.toTypedArray()
        } else {
            actions = resources.getStringArray(R.array.home_action_entries).filter {
                it != getString(R.string.action_launch) && it != getString(R.string.action_deferred_task) && it != getString(
                    R.string.action_pin
                ) && it != getString(R.string.action_unpin) && it != getString(R.string.action_add_pin_shortcut) && it != getString(
                    R.string.action_whitelist
                ) && it != getString(R.string.action_remove_whitelist)
            }.toTypedArray()
        }

        val listView: ListView = bottomSheet.findViewById(R.id.bottom_sheet_list)
        listView.adapter =
            ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, actions)

        listView.setOnItemClickListener { _, _, which, _ ->
            if (selectedList.size == 1)
                onSingleAppAction(selectedList[0], actions[which])
            else
                onMultiAppsAction(selectedList, actions[which])
        }

        if (bottomSheetBehavior.state == BottomSheetBehavior.STATE_HIDDEN) {
                bottomSheetBehavior.state = BottomSheetBehavior.STATE_COLLAPSED
        }
    }

    override fun onItemClick(info: AppInfo) {
        if (info.applicationInfo == null) {
            Snackbar.make(activity.fab, R.string.app_not_installed, Snackbar.LENGTH_LONG)
                .setAction(R.string.action_remove_home) { removeCheckedApp(info.packageName) }
                .show()
            return
        }
        if (multiselect) {
            if (info in selectedList) selectedList.remove(info)
            else selectedList.add(info)
            if (selectedList.isEmpty()) multiselect = false
            updateCurrentList()
            updateBarTitle()
            updateBottomSheet()
            return
        }
        launchApp(info.packageName, info.workingMode)
    }

    override fun onItemLongClick(info: AppInfo, position: Int): Boolean {
        info.applicationInfo ?: return false

        multiselect = true
        binding.refresh.isEnabled = false
        dragMultiSelectHelper.activeDragSelect(position)

        return true
    }

    private fun deselect(update: Boolean = true) {
        multiselect = false
        selectedList.clear()
        if (!update) return
        multiselect = false
        updateCurrentList()
        updateBarTitle()
        updateBottomSheet()
    }

    private fun onSingleAppAction(info: AppInfo, action: String) {
        var takeDeselect = false
        val pkg = info.packageName
        val frozen = AppManager.isAppFrozen(pkg)
        resources.apply {
            when (action) { // R.array.home_action_entries·4
                getString(R.string.action_launch) -> launchApp(pkg, info.workingMode)

                getString(R.string.action_freeze),
                getString(R.string.action_unfreeze) -> setListFrozen(!frozen, listOf(info))

                getString(R.string.action_deferred_task) -> {
                    takeDeselect = true
                    val values = getIntArray(R.array.deferred_task_values)
                    val entries = arrayOfNulls<String>(values.size)
                    values.forEachIndexed { i, it ->
                        entries[i] = getQuantityString(R.plurals.deferred_task_entry, it, it)
                    }
                    MaterialAlertDialogBuilder(activity).setTitle(R.string.action_deferred_task)
                        .setItems(entries) { _, i ->
                            HWork.setDeferredFrozen(pkg, !frozen, values[i].toLong())
                            Snackbar.make(
                                activity.fab, getQuantityString(
                                    R.plurals.msg_deferred_task,
                                    values[i],
                                    values[i],
                                    getString(if (frozen) R.string.action_unfreeze else R.string.action_freeze),
                                    info.name
                                ), Snackbar.LENGTH_INDEFINITE
                            ).setAction(R.string.action_undo) { HWork.cancelWork(pkg) }.show()
                            if (listOf(info) == selectedList) deselect()
                        }.setNegativeButton(android.R.string.cancel, null).show()
                }

                getString(R.string.action_pin),
                getString(R.string.action_unpin) -> {
                    info.pinned = !info.pinned
                    HailData.saveApps()
                    updateCurrentList()
                }

                getString(R.string.action_whitelist),
                getString(R.string.action_remove_whitelist) -> {
                    info.whitelisted = !info.whitelisted
                    HailData.saveApps()
                    info.selected = !info.selected // This is a workaround to make contents not same
                    updateCurrentList()
                }

                getString(R.string.action_working_mode) -> {
                    takeDeselect = true
                    val defaultString =
                        HailData.workingModeText(HailData.MODE_DEFAULT)
                    var selection = getStringArray(R.array.working_mode_values)
                        .indexOf(info.workingMode)
                    MaterialAlertDialogBuilder(activity).setTitle(R.string.working_mode)
                        .setSingleChoiceItems(
                            getStringArray(R.array.working_mode_entries)
                                .mapIndexed { index, s ->
                                    if (index == 0) defaultString
                                    else s
                                }.toTypedArray(), selection
                        ) { _, index ->
                            selection = index
                        }.setPositiveButton(android.R.string.ok) { _, _ ->
                            info.workingMode =
                                getStringArray(R.array.working_mode_values)[selection]
                            HailData.saveApps()
                            if (listOf(info) == selectedList) deselect()
                        }.setNegativeButton(android.R.string.cancel, null).show()
                }

                getString(R.string.action_tag_set) -> {
                    takeDeselect = true
                    showSetTagDialog(listOf(info))
                }

                getString(R.string.action_add_pin_shortcut) -> if (tabs.tabCount > 1) {
                    takeDeselect = true
                    MaterialAlertDialogBuilder(
                        requireActivity()
                    ).setTitle(R.string.action_unfreeze_tag)
                        .setItems(HailData.tags.map { it.first }.toTypedArray()) { _, index ->
                            HShortcuts.addPinShortcut(
                                info,
                                pkg,
                                info.name,
                                HailApi.getIntentForPackage(HailApi.ACTION_LAUNCH, pkg)
                                    .addTag(HailData.tags[index].first)
                            )
                            if (listOf(info) == selectedList) deselect()
                        }.setPositiveButton(R.string.action_skip) { _, _ ->
                            HShortcuts.addPinShortcut(
                                info,
                                pkg,
                                info.name,
                                HailApi.getIntentForPackage(HailApi.ACTION_LAUNCH, pkg)
                            )
                            if (listOf(info) == selectedList) deselect()
                        }.setNegativeButton(android.R.string.cancel, null).show()
                } else HShortcuts.addPinShortcut(
                    info, pkg, info.name, HailApi.getIntentForPackage(HailApi.ACTION_LAUNCH, pkg)
                )

                getString(R.string.action_export_clipboard)

                -> exportToClipboard(listOf(info))

                getString(R.string.action_remove_home) -> removeCheckedApp(pkg)
                getString(R.string.action_unfreeze_remove_home) -> {
                    setListFrozen(false, listOf(info), false)
                    if (!AppManager.isAppFrozen(pkg)) removeCheckedApp(pkg)
                }
            }
        }
        if (!takeDeselect && listOf(info) == selectedList) deselect()
    }

    private fun onMultiAppsAction(list: List<AppInfo>, action: String) {
        when (action) {
            getString(R.string.action_freeze) -> {
                setListFrozen(true, list, false)
                deselect()
            }

            getString(R.string.action_unfreeze) -> {
                setListFrozen(false, list, false)
                deselect()
            }

            getString(R.string.action_working_mode) -> {
                val defaultString =
                    HailData.workingModeText(HailData.MODE_DEFAULT)
                var selection =
                    if (list.all { it.workingMode == list[0].workingMode })
                        resources.getStringArray(R.array.working_mode_values)
                            .indexOf(list[0].workingMode)
                    else -1
                MaterialAlertDialogBuilder(requireActivity()).setTitle(R.string.working_mode)
                    .setSingleChoiceItems(
                        resources.getStringArray(R.array.working_mode_entries)
                            .mapIndexed { index, s ->
                                if (index == 0) defaultString
                                else s
                            }.toTypedArray(), selection
                    ) { _, index ->
                        selection = index
                    }.setPositiveButton(android.R.string.ok) { _, _ ->
                        if (selection != -1) list.forEach {
                            it.workingMode =
                                resources.getStringArray(R.array.working_mode_values)[selection]
                        }
                        deselect()
                    }.setNegativeButton(android.R.string.cancel, null).show()
            }

            getString(R.string.action_tag_set) -> showSetTagDialog(list)

            getString(R.string.action_export_clipboard) -> {
                exportToClipboard(list)
                deselect()
            }

            getString(R.string.action_remove_home) -> {
                list.forEach { removeCheckedApp(it.packageName, false) }
                HailData.saveApps()
                deselect()
            }

            getString(R.string.action_unfreeze_remove_home) -> {
                setListFrozen(false, list, false)
                list.forEach {
                    if (!AppManager.isAppFrozen(it.packageName))
                        removeCheckedApp(it.packageName, false)
                }
                HailData.saveApps()
                deselect()
            }
        }
    }

    private fun launchApp(packageName: String, workingMode: String) {
        if (AppManager.isAppFrozen(packageName) &&
            AppManager.setAppFrozen(packageName, false, workingMode)
        ) {
            updateCurrentList()
        }
        app.packageManager.getLaunchIntentForPackage(packageName)?.let {
            HShortcuts.addDynamicShortcut(packageName)
            startActivity(it)
        } ?: HUI.showToast(R.string.activity_not_found)
    }

    private fun setListFrozen(
        frozen: Boolean, list: List<AppInfo> = HailData.checkedList, updateList: Boolean = true
    ) {
        if (HailData.workingMode == HailData.MODE_DEFAULT) {
            MaterialAlertDialogBuilder(activity).setMessage(R.string.msg_guide)
                .setPositiveButton(android.R.string.ok, null).show()
            return
        } else if (HailData.workingMode == HailData.MODE_SHIZUKU_HIDE) {
            runCatching { HShizuku.isRoot }.onSuccess {
                if (!it) {
                    MaterialAlertDialogBuilder(activity).setMessage(R.string.shizuku_hide_adb)
                        .setPositiveButton(android.R.string.ok, null).show()
                    return
                }
            }
        }
        val filtered = list.filter { AppManager.isAppFrozen(it.packageName) != frozen }
        when (val result = AppManager.setListFrozen(frozen, *filtered.toTypedArray())) {
            null -> HUI.showToast(R.string.permission_denied)
            else -> {
                if (updateList) updateCurrentList()
                HUI.showToast(
                    if (frozen) R.string.msg_freeze else R.string.msg_unfreeze, result
                )
            }
        }
    }

    private fun showSetTagDialog(appList: List<AppInfo>) {
        val checked = BooleanArray(HailData.tags.size,
            if (appList.all { it.tagIdList == appList[0].tagIdList }) { index ->
                HailData.tags[index].second in appList[0].tagIdList
            } else { _ -> false }
        )
        MaterialAlertDialogBuilder(activity).setTitle(R.string.action_tag_set)
            .setMultiChoiceItems(
                HailData.tags.map { it.first }.toTypedArray(), checked
            ) { _, index, isChecked ->
                checked[index] = isChecked
            }.setNeutralButton(R.string.action_tag_add) { _, _ ->
                val size = HailData.tags.size
                showAddTagDialog(HailData.tags) {
                    if (size != HailData.tags.size) {
                        adapter.notifyItemInserted(adapter.itemCount - 1)
                        if (query.isEmpty() && tabs.tabCount == 2) tabs.isVisible = true
                        HailData.saveApps()
                        HailData.saveTags()
                    }
                    showSetTagDialog(appList)
                }
            }.setPositiveButton(android.R.string.ok) { _, _ ->
                val newTagId = checked.toMutableList().mapIndexedNotNull { index, isChecked ->
                    if (isChecked) HailData.tags[index].second else null
                }
                if (newTagId.isEmpty()) appList.forEach {
                    HailData.removeCheckedApp(it.packageName, false)
                } else appList.forEach {
                    if (it.tagIdList != newTagId) {
                        it.tagIdList.clear()
                        it.tagIdList.addAll(newTagId)
                    }
                }
                HailData.saveApps()
                if (appList == selectedList) deselect()
                else updateCurrentList()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun showAddTagDialog(
        tags: MutableList<Pair<String, Int>>,
        onDismissListener: DialogInterface.OnDismissListener? = null
    ) {
        val binding = DialogInputBinding.inflate(layoutInflater)
        binding.inputLayout.setHint(R.string.tag)
        MaterialAlertDialogBuilder(activity).setTitle(R.string.action_tag_add)
            .setView(binding.root).setPositiveButton(android.R.string.ok) { _, _ ->
                val tagName = binding.editText.text.toString()
                val tagId = tagName.hashCode()
                if (tags.any { it.first == tagName || it.second == tagId }) {
                    return@setPositiveButton
                }
                tags.add(tagName to tagId)
            }.setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener(onDismissListener).show()
    }

    private fun showChangeTagDialog() {
        val binding = DialogInputBinding.inflate(layoutInflater)
        binding.inputLayout.setHint(R.string.tag)
        binding.editText.setText(tag.first)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.action_tag_set)
            .setView(binding.root)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val tagName = binding.editText.text.toString()
                val tagId = tagName.hashCode()
                if (HailData.tags.any { it.first == tagName || it.second == tagId }) return@setPositiveButton
                val position = tabs.selectedTabPosition
                val originTagId = HailData.tags[position].second
                val defaultTab = position == 0
                HailData.tags.run {
                    removeAt(position)
                    add(position, tagName to if (defaultTab) 0 else tagId)
                }
                if (!defaultTab) {
                    pagerAdapter.currentList.filter { it.tagIdList.contains(originTagId) }.forEach {
                        it.tagIdList[it.tagIdList.indexOf(originTagId)] = tagId
                    }
                }
                adapter.notifyItemChanged(position)
                HailData.saveApps()
                HailData.saveTags()
            }.setNeutralButton(R.string.action_tag_remove) { _, _ ->
                val position = tabs.selectedTabPosition
                pagerAdapter.currentList.forEach {
                    it.tagIdList.remove(HailData.tags[position].second)
                    if (it.tagIdList.isEmpty()) HailData.checkedList.remove(it)
                }
                tabs.selectTab(tabs.getTabAt(0))
                HailData.tags.removeAt(position)
                adapter.notifyItemRemoved(position)
                if (tabs.tabCount == 1) tabs.isVisible = false
                HailData.saveApps()
                HailData.saveTags()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun exportToClipboard(list: List<AppInfo>) {
        if (list.isEmpty()) return
        HUI.copyText(if (list.size > 1) JSONArray().run {
            list.forEach { put(it.packageName) }
            toString()
        } else list[0].packageName)
        HUI.showToast(
            R.string.msg_exported, if (list.size > 1) list.size.toString() else list[0].name
        )
    }

    private fun importFromClipboard() = runCatching {
        val str = HUI.pasteText() ?: throw IllegalArgumentException()
        val json = if (str.contains('[')) JSONArray(
            str.substring(
                str.indexOf('[')..str.indexOf(']', str.indexOf('['))
            )
        )
        else JSONArray().put(str)
        var i = 0
        for (index in 0 until json.length()) {
            val pkg = json.getString(index)
            if (HPackages.getApplicationInfoOrNull(pkg) != null && !HailData.isChecked(pkg)) {
                HailData.addCheckedApp(pkg, false, mutableListOf(tag.second))
                i++
            }
        }
        if (i > 0) {
            HailData.saveApps()
            updateCurrentList()
        }
        HUI.showToast(getString(R.string.msg_imported, i.toString()))
    }

    private suspend fun importFrozenApp() = withContext(Dispatchers.IO) {
        HPackages.getInstalledApplications().map { it.packageName }
            .filter { AppManager.isAppFrozen(it) && !HailData.isChecked(it) }
            .onEach { HailData.addCheckedApp(it, false, mutableListOf(tag.second)) }.size
    }

    private fun removeCheckedApp(packageName: String, saveApps: Boolean = true) {
        HailData.removeCheckedApp(packageName, saveApps)
        if (saveApps) updateCurrentList()
    }

    private fun MenuItem.updateIcon() = icon?.setTint(
        MaterialColors.getColor(
            activity.findViewById(R.id.toolbar),
            if (multiselect) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOnSurface
        )
    )

    override fun onMenuItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_freeze_current -> setListFrozen(
                true,
                pagerAdapter.currentList.filterNot { it.whitelisted })

            R.id.action_unfreeze_current -> setListFrozen(false, pagerAdapter.currentList)
            R.id.action_freeze_all -> setListFrozen(true)
            R.id.action_unfreeze_all -> setListFrozen(false)
            R.id.action_freeze_non_whitelisted -> setListFrozen(
                true,
                HailData.checkedList.filterNot { it.whitelisted })

            R.id.action_import_clipboard -> importFromClipboard()
            R.id.action_import_frozen -> lifecycleScope.launch {
                val size = importFrozenApp()
                if (size > 0) {
                    HailData.saveApps()
                    updateCurrentList()
                }
                HUI.showToast(getString(R.string.msg_imported, size.toString()))
            }

            R.id.action_tab_sort -> {
                showTagsDialog(HailData.tags.toMutableList())
            }

            R.id.action_export_current -> exportToClipboard(pagerAdapter.currentList)
            R.id.action_export_all -> exportToClipboard(HailData.checkedList)
            R.id.action_select_apps -> findNavController().navigate(R.id.nav_apps)
            R.id.action_settings -> findNavController().navigate(R.id.nav_settings)
        }
        return false
    }

    private fun showTagsDialog(tags: MutableList<Pair<String, Int>>) {
        val binding = DialogTabsBinding.inflate(layoutInflater)
        val tabsAdapter = TabsAdapter()
        tabsAdapter.apply {
            submitList(tags.toList())
            setOnItemMoveListener { fromPosition, toPosition ->
                tags.run {
                    add(toPosition, removeAt(fromPosition))
                    submitList(toList())
                }
            }
        }
        binding.recyclerView.apply {
            layoutManager = LinearLayoutManager(activity)
            adapter = tabsAdapter
        }
        MaterialAlertDialogBuilder(activity).setView(binding.root)
            .setTitle(R.string.action_tabs_sort)
            .setNeutralButton(R.string.action_tag_add) { _, _ ->
                showAddTagDialog(tags) { showTagsDialog(tags) }
            }.setPositiveButton(android.R.string.ok) { _, _ ->
                HailData.tags.clear()
                HailData.tags.addAll(tabsAdapter.currentList)
                adapter.notifyItemRangeChanged(0, adapter.itemCount)
                HailData.saveTags()
                updateCurrentList()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.menu_home, menu)
        val searchView = menu.findItem(R.id.action_search).actionView as SearchView
        if (HailData.nineKeySearch) {
            val editText =
                searchView.findViewById<EditText>(androidx.appcompat.R.id.search_src_text)
            editText.inputType = InputType.TYPE_CLASS_PHONE
        }
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            private var inited = false
            override fun onQueryTextChange(newText: String): Boolean {
                if (inited) {
                    query = newText
                    tabs.isVisible = query.isEmpty() && tabs.tabCount > 1
                    updateCurrentList()
                } else inited = true
                return true
            }

            override fun onQueryTextSubmit(query: String): Boolean = true
        })
    }

    override fun onDestroyView() {
        pagerAdapter.onDestroy()
        super.onDestroyView()
        _binding = null
    }
}