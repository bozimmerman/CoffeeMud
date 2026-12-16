package com.planet_ink.coffee_mud.Abilities.Common;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.collections.*;
import com.planet_ink.coffee_mud.Abilities.interfaces.*;
import com.planet_ink.coffee_mud.Areas.interfaces.*;
import com.planet_ink.coffee_mud.Behaviors.interfaces.*;
import com.planet_ink.coffee_mud.CharClasses.interfaces.*;
import com.planet_ink.coffee_mud.Commands.interfaces.*;
import com.planet_ink.coffee_mud.Common.interfaces.*;
import com.planet_ink.coffee_mud.Exits.interfaces.*;
import com.planet_ink.coffee_mud.Items.interfaces.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.*;
import com.planet_ink.coffee_mud.Locales.interfaces.*;
import com.planet_ink.coffee_mud.MOBS.interfaces.*;
import com.planet_ink.coffee_mud.Races.interfaces.*;

import java.util.*;

/*
   Copyright 2026-2026 Bo Zimmerman

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
*/
public class Babysitting extends CommonSkill implements RecipeDriven
{
	@Override
	public String ID()
	{
		return "Babysitting";
	}

	private final static String	localizedName	= CMLib.lang().L("Babysitting");

	@Override
	public String name()
	{
		return localizedName;
	}

	private final static String	localizedStaticDisplay	= CMLib.lang().L("(Babysitting)");

	@Override
	public String displayText()
	{
		if((watched != null)&&(!watched.isEmpty()))
			return L("(Babysitting: @x1 watched)", ""+watched.size());
		return localizedStaticDisplay;
	}

	private static final String[]	triggerStrings	= I(new String[] { "BABYSIT", "BABYSITTING" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	@Override
	protected int canAffectCode()
	{
		return CAN_MOBS;
	}

	@Override
	protected int canTargetCode()
	{
		return 0;
	}

	@Override
	public int abstractQuality()
	{
		return Ability.QUALITY_INDIFFERENT;
	}

	@Override
	public int usageType()
	{
		return Ability.USAGE_MOVEMENT;
	}

	@Override
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL | Ability.DOMAIN_ALERT;
	}

	@Override
	public boolean canBeDoneSittingDown()
	{
		return true;
	}

	protected static class WatchEntry
	{
		final PhysicalAgent	target;
		final String		ownerName;
		final long			dropTime;
		boolean				toldPoor	= false;

		WatchEntry(final PhysicalAgent target, final String ownerName, final long dropTime)
		{
			this.target = target;
			this.ownerName = ownerName;
			this.dropTime = dropTime;
		}
	}

	protected double							feeD			= 1.0;
	protected List<String>						watchTypeNames	= new ArrayList<String>();
	protected Map<PhysicalAgent, WatchEntry>	watched			= null;
	protected Map<PhysicalAgent, String>		released		= null;
	protected Map<Item, String>					itemOwners		= null;
	protected boolean							processing		= false;

	@Override
	public String miscTextFormat()
	{
		return "(((FEE=[DECIMAL(prompt=Daily fee/colh=Daily fee)])"
			+"/(WATCH=(\")([STRING(prompt=Watched types/colh=Watched types)]..,)(\")))...)";
	}

	@Override
	public String text()
	{
		return "FEE=" + feeD + " WATCH=\"" + CMParms.combineWith(watchTypeNames, ',') + "\"";
	}

	@Override
	public void setMiscText(final String newMiscText)
	{
		super.setMiscText(newMiscText);
		if((newMiscText == null)||(newMiscText.length() == 0))
			return;
		feeD = CMParms.getParmDouble(newMiscText, "FEE", feeD);
		final String watchStr = CMParms.getParmStr(newMiscText, "WATCH", null);
		if(watchStr != null)
			watchTypeNames = CMParms.parseCommas(watchStr, true);
	}

	protected static class WatchType
	{
		protected final String name;
		protected final int rank;
		protected final String mask;

		protected WatchType(final String name, final int rank, final String mask)
		{
			this.name = name;
			this.rank = rank;
			this.mask = mask;
		}
	}

	@Override
	public List<List<String>> fetchRecipes()
	{
		return loadRecipes(getRecipeFilename());
	}

	@Override
	public String getRecipeFormat()
	{
		return "ITEM_NAME\tITEM_LEVEL\tZAPPERMASK";
	}

	@Override
	public String getRecipeFilename()
	{
		return "watching.txt";
	}

	@Override
	public List<String> matchingRecipeNames(final String recipeName, final boolean beLoose)
	{
		final List<String> matches = new Vector<String>();
		for(final List<String> list : fetchRecipes())
		{
			if(list.size() <= RecipeDriven.RCP_FINALNAME)
				continue;
			final String name = list.get(RecipeDriven.RCP_FINALNAME).trim();
			if(name.equalsIgnoreCase(recipeName)
			||(beLoose && (name.toUpperCase().indexOf(recipeName.toUpperCase()) >= 0)))
				matches.add(name);
		}
		return matches;
	}

	@Override
	public Pair<String, Integer> getDecodedItemNameAndLevel(final List<String> recipe)
	{
		final String name = (recipe.size() > RecipeDriven.RCP_FINALNAME) ? recipe.get(RecipeDriven.RCP_FINALNAME).trim() : "";
		final int rank = (recipe.size() > RecipeDriven.RCP_LEVEL) ? CMath.s_int(recipe.get(RecipeDriven.RCP_LEVEL).trim()) : 0;
		return new Pair<String, Integer>(name, Integer.valueOf(rank));
	}

	protected List<WatchType> watchingTypes(final MOB mob, final boolean checkRank)
	{
		final List<WatchType> types = new ArrayList<WatchType>();
		final Pair<String, Integer> diversify = mob.fetchExpertise("DIVERSIFYING");
		final int rank = ((diversify == null)||(diversify.second == null)) ? 0 : diversify.second.intValue();
		int defaultRank = 0;
		for(final List<String> recipe : fetchRecipes())
		{
			if(recipe.size() < 2)
				continue;
			final String typeName = recipe.get(RecipeDriven.RCP_FINALNAME).trim();
			if(typeName.length() == 0)
				continue;
			int rankNeeded = defaultRank++;
			final String rankStr = recipe.get(RecipeDriven.RCP_LEVEL).trim();
			if(CMath.isInteger(rankStr))
				rankNeeded = CMath.s_int(rankStr);
			final String mask = (recipe.size() > 2) ? recipe.get(2).trim() : "";
			if((!checkRank)||(rankNeeded <= rank))
				types.add(new WatchType(typeName, rankNeeded, mask));
		}
		return types;
	}

	protected List<String> watchingTypeNames(final MOB mob, final boolean checkRank)
	{
		final List<String> names = new ArrayList<String>();
		for(final WatchType type : watchingTypes(mob, checkRank))
			names.add(type.name);
		return names;
	}

	protected boolean watchTypeMatches(final String typeName, final String token)
	{
		final String t = typeName.toLowerCase().trim();
		final String s = token.toLowerCase().trim();
		if(t.equals(s))
			return true;
		if(s.endsWith("s")&&t.equals(s.substring(0, s.length()-1)))
			return true;
		if(t.endsWith("s")&&s.equals(t.substring(0, t.length()-1)))
			return true;
		if(s.endsWith("es")&&t.equals(s.substring(0, s.length()-2)))
			return true;
		if(t.endsWith("es")&&s.equals(t.substring(0, t.length()-2)))
			return true;
		if(t.endsWith("ies")&&s.equals(t.substring(0, t.length()-3)+"y"))
			return true;
		if(s.endsWith("ies")&&t.equals(s.substring(0, s.length()-3)+"y"))
			return true;
		if(t.endsWith("ren")&&s.equals(t.substring(0, t.length()-3)))
			return true;
		if(s.endsWith("ren")&&t.equals(s.substring(0, s.length()-3)))
			return true;
		return false;
	}

	protected boolean matchesWatchTypes(final Environmental E, final MOB watcherM)
	{
		if((E == null)||(watcherM == null))
			return false;
		final List<WatchType> allowed = watchingTypes(watcherM, true);
		if(allowed.isEmpty())
			return false;
		for(final WatchType type : allowed)
		{
			boolean chosen = watchTypeNames.isEmpty();
			if(!chosen)
			{
				for(final String chosenName : watchTypeNames)
				{
					if(watchTypeMatches(type.name, chosenName))
					{
						chosen = true;
						break;
					}
				}
			}
			if(!chosen)
				continue;
			if((type.mask.length() == 0)||(CMLib.masking().maskCheck(type.mask, E, true)))
				return true;
		}
		return false;
	}

	protected PhysicalAgent watchedTargetIn(final PhysicalAgent P)
	{
		if(P == null)
			return null;
		if((watched != null)&&watched.containsKey(P))
			return P;
		if(P instanceof Container)
		{
			final List<Item> V = ((Container)P).getDeepContents();
			for(int i = 0; i < V.size(); i++)
			{
				final PhysicalAgent O = watchedTargetIn(V.get(i));
				if(O != null)
					return O;
			}
		}
		else
		if(P instanceof MOB)
		{
			final MOB M = (MOB)P;
			for(int i = 0; i < M.numItems(); i++)
			{
				final Item I = M.getItem(i);
				if(I == null)
					continue;
				final PhysicalAgent O = watchedTargetIn(I);
				if(O != null)
					return O;
			}
		}
		return null;
	}

	protected boolean isTargetHere(final PhysicalAgent P, final MOB watcherM, final Room R)
	{
		if((P == null)||(R == null))
			return false;
		if(P instanceof MOB)
			return ((MOB)P).location() == R;
		return R.isHere(P) || ((P instanceof Item)&&watcherM.isMine(P));
	}

	protected boolean returnWatchedItem(final MOB watcherM, final Item I, final String ownerName, final boolean notify)
	{
		if((watcherM == null)||(I == null)||(I.amDestroyed())||(ownerName == null))
			return false;
		MOB ownerM = CMLib.players().getPlayer(ownerName);
		if(ownerM == null)
			ownerM = CMLib.players().getLoadPlayerAllHosts(ownerName);
		final Room R = watcherM.location();
		if(ownerM != null)
		{
			I.unWear();
			I.setContainer(null);
			if(watcherM.isMine(I))
			{
				watcherM.delItem(I);
				if(watcherM.isPlayer())
					CMLib.database().DBUpdatePlayerItems(watcherM);
			}
			else
			if((R != null)&&R.isContent(I))
				R.delItem(I);
			if(!ownerM.isMine(I))
				ownerM.addItem(I);
			CMLib.database().DBUpdatePlayerItems(ownerM);
			if(notify)
			{
				watcherM.tell(L("You return @x1 to @x2 free of charge.", I.name(), ownerName));
				ownerM.tell(L("@x1 has returned your @x2 free of charge.", watcherM.name(), I.name()));
			}
			return true;
		}
		PostOffice P = null;
		for(final Enumeration<PostOffice> e = CMLib.city().postOffices(); e.hasMoreElements();)
		{
			P = e.nextElement();
			if(P != null)
				break;
		}
		if(P != null)
		{
			I.unWear();
			I.setContainer(null);
			if(watcherM.isMine(I))
			{
				watcherM.delItem(I);
				if(watcherM.isPlayer())
					CMLib.database().DBUpdatePlayerItems(watcherM);
			}
			else
			if((R != null)&&R.isContent(I))
				R.delItem(I);
			P.addToBox(ownerName, I, watcherM.Name(), ownerName, System.currentTimeMillis(), 0.0);
			if(notify)
				watcherM.tell(L("You mail @x1 back to @x2 free of charge.", I.name(), ownerName));
			return true;
		}
		return false;
	}

	protected double getMaxFee(final MOB mob)
	{
		int extra = adjustedLevel(mob, 0) - CMLib.ableMapper().lowestQualifyingLevel(ID());
		if(extra < 0)
			extra = 0;
		return extra;
	}

	protected void processWatch(final MOB watcherM, final Room R)
	{
		if(processing||(R == null))
			return;
		processing = true;
		try
		{
			if(watched == null)
				watched = new HashMap<PhysicalAgent, WatchEntry>();
			if(released == null)
				released = new HashMap<PhysicalAgent, String>();
			for(final Iterator<Map.Entry<PhysicalAgent, String>> e = released.entrySet().iterator(); e.hasNext();)
			{
				final Map.Entry<PhysicalAgent, String> ent = e.next();
				final PhysicalAgent P = ent.getKey();
				final boolean inRoom = isTargetHere(P, watcherM, R);
				if(P.amDestroyed()||(!inRoom))
				{
					e.remove();
					continue;
				}
				for(int i = 0; i < R.numInhabitants(); i++)
				{
					final MOB M = R.fetchInhabitant(i);
					if((M != null)&&M.Name().equalsIgnoreCase(ent.getValue()))
					{
						e.remove();
						break;
					}
				}
			}
			if(itemOwners != null)
			{
				for(final Iterator<Map.Entry<Item, String>> e = itemOwners.entrySet().iterator(); e.hasNext();)
				{
					final Item I = e.next().getKey();
					if((I == null)||(I.amDestroyed())||(!isTargetHere(I, watcherM, R)))
						e.remove();
				}
			}
			final long now = System.currentTimeMillis();
			final long milliHour = Math.max(1, CMProps.getMillisPerMudHour());
			final TimeClock timeObj = R.getArea() == null ? null : R.getArea().getTimeObj();
			final long hoursInDay = (timeObj == null ? 24 : Math.max(1, timeObj.getHoursInDay()));
			final long milliDay = Math.max(1, milliHour * hoursInDay);
			final double maxTotal = feeD * Math.max(1, watcherM.phyStats().level());
			final String currency = CMLib.beanCounter().getCurrency(watcherM);
			for(final WatchEntry we : new ArrayList<WatchEntry>(watched.values()))
			{
				final PhysicalAgent P = we.target;
				final boolean inRoom = isTargetHere(P, watcherM, R);
				if(P.amDestroyed()||(!inRoom))
				{
					watched.remove(P);
					continue;
				}
				final long elapsed = Math.max(0, now - we.dropTime);
				double owed = 0.0;
				if(elapsed > milliHour)
					owed = feeD * ((double)elapsed / (double)milliDay);
				owed = Math.round(owed * 100.0) / 100.0;
				if((feeD > 0.0)&&(maxTotal > 0.0)&&(owed >= maxTotal))
				{
					if((P instanceof Item)&&watcherM.isMine(P))
					{
						final Item I = (Item)P;
						I.unWear();
						I.setContainer(null);
						watcherM.delItem(I);
						if(!R.isContent(I))
							R.addItem(I, ItemPossessor.Expire.Player_Drop);
					}
					watched.remove(P);
					released.put(P, we.ownerName);
					watcherM.tell(L("You can no longer watch @x1, so you stop.", P.name()));
					final MOB ownerOffline = CMLib.players().getPlayer(we.ownerName);
					if(ownerOffline != null)
						ownerOffline.tell(L("@x1 is no longer watching your @x2, so it is no longer protected.", watcherM.name(), P.name()));
					continue;
				}
				MOB ownerM = null;
				for(int i = 0; i < R.numInhabitants(); i++)
				{
					final MOB M = R.fetchInhabitant(i);
					if((M != null)&&(M.Name().equalsIgnoreCase(we.ownerName)))
					{
						ownerM = M;
						break;
					}
				}
				if(ownerM != null)
				{
					if(owed <= 0.0)
					{
						if((P instanceof Item)&&watcherM.isMine(P))
							returnWatchedItem(watcherM, (Item)P, we.ownerName, false);
						watched.remove(P);
						ownerM.tell(L("You collect your @x1 from @x2. There is no charge.", P.name(), watcherM.name()));
						watcherM.tell(L("@x1 has collected @x2. There is no charge.", ownerM.name(), P.name()));
					}
					else
					if(CMLib.beanCounter().getTotalAbsoluteValue(ownerM, currency) >= (owed - 0.0001))
					{
						final String priceStr = CMLib.beanCounter().abbreviatedPrice(currency, owed);
						CMLib.commands().postSay(watcherM, ownerM, L("That will be @x1 for watching your @x2.", priceStr, P.name()), true, false);
						CMLib.beanCounter().subtractMoney(ownerM, currency, owed);
						CMLib.beanCounter().giveSomeoneMoney(watcherM, currency, owed);
						if((P instanceof Item)&&watcherM.isMine(P))
							returnWatchedItem(watcherM, (Item)P, we.ownerName, false);
						watched.remove(P);
						ownerM.tell(L("You pay @x1 @x2 for watching your @x3.", watcherM.name(), priceStr, P.name()));
						watcherM.tell(L("@x1 pays you @x2 for watching @x3.", ownerM.name(), priceStr, P.name()));
					}
					else
					if(!we.toldPoor)
					{
						we.toldPoor = true;
						ownerM.tell(L("You don't have the @x1 it takes to watch your @x2. @x3 will keep watching until the maximum fee is reached.",
							CMLib.beanCounter().abbreviatedPrice(currency, owed), P.name(), watcherM.name()));
						watcherM.tell(L("@x1 does not have the @x2 fee for @x3. You will keep watching.",
							ownerM.name(), CMLib.beanCounter().abbreviatedPrice(currency, owed), P.name()));
					}
				}
			}
			int extra = adjustedLevel(watcherM, 0) - CMLib.ableMapper().lowestQualifyingLevel(ID());
			if(extra < 0)
				extra = 0;
			final int maxTargets = 4 + (extra / 5);
			if(watched.size() < maxTargets)
			{
				final List<PhysicalAgent> candidates = new ArrayList<PhysicalAgent>();
				if(itemOwners != null)
				{
					for(final Item I : new ArrayList<Item>(itemOwners.keySet()))
					{
						if((I != null)&&(!I.amDestroyed())&&watcherM.isMine(I)&&(!candidates.contains(I)))
							candidates.add(I);
					}
				}
				for(final Enumeration<Item> e = R.items(); e.hasMoreElements();)
				{
					final Item I = e.nextElement();
					if((I != null)&&(!I.amDestroyed()))
						candidates.add(I);
				}
				for(final Enumeration<MOB> e = R.inhabitants(); e.hasMoreElements();)
				{
					final MOB M = e.nextElement();
					if((M != null)&&(M != watcherM)&&(!M.amDestroyed()))
						candidates.add(M);
				}
				for(final PhysicalAgent P : candidates)
				{
					if(watched.size() >= maxTargets)
						break;
					if((P == watcherM)||watched.containsKey(P)||released.containsKey(P)||P.amDestroyed())
						continue;
					if((P instanceof MOB)&&(!((MOB)P).isMonster()))
						continue;
					MOB ownerM = null;
					String ownerName = null;
					if(P instanceof Item)
					{
						final Item I = (Item)P;
						if(itemOwners != null)
							ownerName = itemOwners.get(I);
					}
					else
					if(P instanceof MOB)
					{
						final MOB M = (MOB)P;
						if((M.amFollowing() != null)&&((M.amFollowing().isPlayer())||(!M.amFollowing().isMonster())))
							ownerM = M.amFollowing();
						if((ownerM == null)&&(P instanceof Rideable))
						{
							final Rideable ride = (Rideable)P;
							for(int r = 0; r < ride.numRiders(); r++)
							{
								final Rider rider = ride.fetchRider(r);
								if((rider instanceof MOB)&&(!((MOB)rider).isMonster()))
								{
									ownerM = (MOB)rider;
									break;
								}
							}
						}
					}
					if(ownerM == null)
					{
						if(ownerName == null)
							continue;
						ownerM = CMLib.players().getPlayer(ownerName);
					}
					else
						ownerName = ownerM.Name();
					if((ownerName == null)||(ownerName.equalsIgnoreCase(watcherM.Name())))
						continue;
					boolean ownerHere = false;
					if(ownerM != null)
					{
						for(int i = 0; i < R.numInhabitants(); i++)
						{
							if(R.fetchInhabitant(i) == ownerM)
							{
								ownerHere = true;
								break;
							}
						}
					}
					if(ownerHere)
						continue;
					if(!matchesWatchTypes(P, watcherM))
						continue;
					watched.put(P, new WatchEntry(P, ownerName, now));
					watcherM.tell(L("You begin watching @x1 for @x2.", P.name(), ownerName));
				}
			}
		}
		finally
		{
			processing = false;
		}
	}

	@Override
	public void unInvoke()
	{
		if((affected instanceof MOB)&&(watched != null))
		{
			final MOB watcherM = (MOB)affected;
			for(final WatchEntry we : new ArrayList<WatchEntry>(watched.values()))
			{
				if((we.target instanceof Item)&&watcherM.isMine(we.target))
					returnWatchedItem(watcherM, (Item)we.target, we.ownerName, false);
			}
		}
		if(watched != null)
			watched.clear();
		watched = null;
		if(released != null)
			released.clear();
		released = null;
		if(itemOwners != null)
			itemOwners.clear();
		itemOwners = null;
		if((affected instanceof MOB)&&(!super.aborted))
			((MOB)affected).tell(L("You stop babysitting."));
		super.unInvoke();
	}

	@Override
	public boolean okMessage(final Environmental myHost, final CMMsg msg)
	{
		if((myHost instanceof MOB)
		&&(myHost == affected)
		&&(affected instanceof MOB)
		&&((msg.sourceMinor() == CMMsg.TYP_SHUTDOWN)
			||((msg.sourceMinor() == CMMsg.TYP_QUIT)&&(msg.amISource((MOB)affected)))))
		{
			final MOB watcherM = (MOB)affected;
			if(watched != null)
			{
				for(final WatchEntry we : new ArrayList<WatchEntry>(watched.values()))
				{
					if(we.target instanceof Item)
						returnWatchedItem(watcherM, (Item)we.target, we.ownerName, true);
				}
				watched.clear();
			}
		}
		if(!super.okMessage(myHost, msg))
			return false;
		if(!(affected instanceof MOB))
			return true;
		final MOB watcherM = (MOB)affected;
		if((watched == null)||(watched.isEmpty()))
			return true;
		final Room R = watcherM.location();
		final PhysicalAgent watchedTarget = (msg.target() instanceof PhysicalAgent)
			? watchedTargetIn((PhysicalAgent)msg.target()) : null;
		final WatchEntry watchedEntry = (watchedTarget == null) ? null : watched.get(watchedTarget);
		if(watchedEntry != null)
		{
			switch(msg.targetMinor())
			{
			case CMMsg.TYP_GET:
			case CMMsg.TYP_REMOVE:
			case CMMsg.TYP_PULL:
			case CMMsg.TYP_PUSH:
			case CMMsg.TYP_HOLD:
			case CMMsg.TYP_WEAR:
			case CMMsg.TYP_WIELD:
			case CMMsg.TYP_MOUNT:
			case CMMsg.TYP_FOLLOW:
			case CMMsg.TYP_ORDER:
			case CMMsg.TYP_CAST_SPELL:
			case CMMsg.TYP_THROW:
				if(watchedTarget!=null)
				{
					if(msg.source() == watcherM)
						msg.source().tell(L("You cannot take @x1 while you are watching it.", watchedTarget.name()));
					else
					if(msg.source().Name().equalsIgnoreCase(watchedEntry.ownerName))
						msg.source().tell(L("You must settle the watching fee with @x1 before taking @x2.", watcherM.name(), watchedTarget.name()));
					else
						msg.source().tell(L("@x1 is under the watchful eye of @x2.", watchedTarget.name(), watcherM.name()));
					return false;
				}
				break;
			default:
				break;
			}
		}
		if(msg.targetMajor(CMMsg.MASK_MALICIOUS)
		&&((msg.target() == R)
			||(watchedEntry != null)
			||((msg.source() instanceof PhysicalAgent)&&watched.containsKey(msg.source()))))
		{
			msg.source().tell(L("Not in my @1 you don't!", R == null ? "room" : R.displayText(msg.source())));
			return false;
		}
		if(msg.targetMinor() == CMMsg.TYP_LEAVE)
		{
			final PhysicalAgent carried = (msg.source() instanceof PhysicalAgent)
				? watchedTargetIn(msg.source()) : null;
			if(carried != null)
			{
				if((msg.tool() instanceof Ability)
				&&(CMath.bset(((Ability)msg.tool()).flags(), Ability.FLAG_SUMMONING|Ability.FLAG_TRANSPORTING)))
				{
					if(R != null)
						R.showHappens(CMMsg.MSG_OK_VISUAL, L("Magic energy fizzles and is absorbed into the air."));
					return false;
				}
				CMLib.commands().postSay(watcherM, msg.source(),
					L("I'm afraid that my fees are still owed on @x1.", carried.name()), true, false);
				return false;
			}
		}
		return true;
	}

	@Override
	public void executeMsg(final Environmental myHost, final CMMsg msg)
	{
		super.executeMsg(myHost, msg);
		if(!(affected instanceof MOB))
			return;
		final MOB watcherM = (MOB)affected;
		final Room R = watcherM.location();
		if(R == null)
			return;
		if((msg.targetMinor() == CMMsg.TYP_ENTER)
		&&(msg.target() == R)
		&&(msg.source() != watcherM))
		{
			final String currency = CMLib.beanCounter().getCurrency(watcherM);
			final double maxTotal = feeD * Math.max(1, watcherM.phyStats().level());
			CMLib.commands().postSay(watcherM, msg.source(),
				L("Welcome! I charge @x1 per day to watch over things. Uncollected items left after @x2 has been paid in full will be left unguarded.",
					CMLib.beanCounter().abbreviatedPrice(currency, feeD),
					CMLib.beanCounter().abbreviatedPrice(currency, maxTotal)), true, false);
		}
		if((msg.targetMinor() == CMMsg.TYP_DROP)
		&&(msg.target() instanceof Item)
		&&(msg.source() != watcherM))
		{
			if(itemOwners == null)
				itemOwners = new HashMap<Item, String>();
			itemOwners.put((Item)msg.target(), msg.source().Name());
		}
		if((msg.targetMinor() == CMMsg.TYP_GIVE)
		&&(msg.target() == watcherM)
		&&(msg.source() != watcherM)
		&&(msg.tool() instanceof Item))
		{
			if(itemOwners == null)
				itemOwners = new HashMap<Item, String>();
			itemOwners.put((Item)msg.tool(), msg.source().Name());
		}
		if((msg.targetMinor() == CMMsg.TYP_ENTER)
		||(msg.targetMinor() == CMMsg.TYP_LEAVE)
		||(msg.targetMinor() == CMMsg.TYP_DROP)
		||(msg.targetMinor() == CMMsg.TYP_GET)
		||(msg.targetMinor() == CMMsg.TYP_PUT)
		||(msg.targetMinor() == CMMsg.TYP_REMOVE)
		||(msg.targetMinor() == CMMsg.TYP_GIVE)
		||(msg.targetMinor() == CMMsg.TYP_SELL))
			processWatch(watcherM, R);
	}

	@Override
	public boolean tick(final Tickable ticking, final int tickID)
	{
		if(super.amDestroyed||super.unInvoked)
			return false;
		if(!(affected instanceof MOB))
			return true;
		final MOB watcherM = (MOB)affected;
		if((tickID == Tickable.TICKID_MOB)&&(!CMLib.flags().isAliveAwakeMobileUnbound(watcherM, true)))
		{
			aborted = true;
			unInvoke();
			return false;
		}
		final Room R = watcherM.location();
		if((R == null)||((activityRoom != null)&&(activityRoom != R)))
		{
			unInvoke();
			return false;
		}
		if(activityRoom == null)
			activityRoom = R;
		processWatch(watcherM, R);
		return true;
	}

	protected void startService(final MOB mob, final double actualFee, final List<String> types, final int asLevel)
	{
		feeD = actualFee;
		watchTypeNames = new ArrayList<String>(types);
		watched = null;
		final Ability A = beneficialAffect(mob, mob, asLevel, 0);
		if(A instanceof Babysitting)
		{
			final Babysitting B = (Babysitting)A;
			B.feeD = actualFee;
			B.watchTypeNames = new ArrayList<String>(types);
			B.watched = new HashMap<PhysicalAgent, WatchEntry>();
			B.activityRoom = mob.location();
		}
		final String currency = CMLib.beanCounter().getCurrency(mob);
		final double maxTotal = actualFee * Math.max(1, mob.phyStats().level());
		mob.tell(L("You are now babysitting @x1 for @x2 per day, up to a maximum fee of @x3. Uncollected items left after that will be left unguarded.",
			CMParms.toListString(types),
			CMLib.beanCounter().abbreviatedPrice(currency, actualFee),
			CMLib.beanCounter().abbreviatedPrice(currency, maxTotal)));
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		if(mob == null)
			return false;
		final Room R = mob.location();
		if(R == null)
			return false;
		final Ability eff = mob.fetchEffect(ID());
		if((commands.size() > 0)&&(commands.get(0).equalsIgnoreCase("stop")))
		{
			if(!(eff instanceof Babysitting))
			{
				mob.tell(L("You are not babysitting."));
				return false;
			}
			eff.unInvoke();
			return true;
		}
		if(eff instanceof Babysitting)
		{
			if(commands.size() == 0)
			{
				final Babysitting B = (Babysitting)eff;
				mob.tell(L("You are already babysitting for @x1 per day and watching @x2 targets.",
					CMLib.beanCounter().abbreviatedPrice(CMLib.beanCounter().getCurrency(mob), B.feeD),
					"" + ((B.watched == null) ? 0 : B.watched.size())));
				return true;
			}
			mob.tell(L("You are already babysitting."));
			return false;
		}
		final List<String> allTypes = watchingTypeNames(mob, false);
		final List<String> allowed = watchingTypeNames(mob, true);
		final List<String> chosen = new ArrayList<String>();
		double feeD = Math.min(1.0, getMaxFee(mob));
		boolean feeGiven = false;
		for(final String cmd : commands)
		{
			final List<String> tokens = CMParms.parseCommas(cmd, true);
			for(final String rawToken : tokens)
			{
				final String token = rawToken.trim();
				if(token.length() == 0)
					continue;
				if(CMath.isNumber(token))
				{
					feeD = CMath.s_double(token);
					feeGiven = true;
					continue;
				}
				String canonical = null;
				for(final String a : allowed)
				{
					if(watchTypeMatches(a, token))
					{
						canonical = a;
						break;
					}
				}
				if(canonical == null)
				{
					boolean knownType = false;
					for(final String k : allTypes)
					{
						if(watchTypeMatches(k, token))
						{
							knownType = true;
							break;
						}
					}
					if(knownType)
						mob.tell(L("You are not skilled enough in Diversifying to watch @x1.", token));
					else
						mob.tell(L("You don't know how to watch '@x1'.", token));
					return false;
				}
				if(!CMParms.containsIgnoreCase(chosen, canonical))
					chosen.add(canonical);
			}
		}
		if(chosen.isEmpty())
			chosen.addAll(allowed);
		if(chosen.isEmpty())
		{
			mob.tell(L("You don't know how to watch anything yet."));
			return false;
		}
		if((!feeGiven)&&(feeD < 0.0))
			feeD = 0.0;
		if(feeD < 0.0)
		{
			mob.tell(L("You must charge a positive fee."));
			return false;
		}
		final double maxFee = getMaxFee(mob);
		if(feeD > (maxFee + 0.0001))
		{
			mob.tell(L("You may not charge more than @x1 per day for babysitting.",
				CMLib.beanCounter().abbreviatedPrice(CMLib.beanCounter().getCurrency(mob), maxFee)));
			return false;
		}
		if(!super.invoke(mob, commands, givenTarget, auto, asLevel))
			return false;
		final boolean success = proficiencyCheck(mob, 0, auto);
		final double actualFee = success ? feeD : (feeD / 2.0);
		final CMMsg msg = CMClass.getMsg(mob, mob, this, auto ? CMMsg.MASK_ALWAYS : CMMsg.MSG_SPEAK,
			auto ? "" : L("<S-NAME> start(s) babysitting."));
		if(success)
		{
			if(R.okMessage(mob, msg))
			{
				R.send(mob, msg);
				startService(mob, actualFee, chosen, asLevel);
				return true;
			}
		}
		else
		{
			if(R.okMessage(mob, msg))
			{
				R.send(mob, msg);
				startService(mob, actualFee, chosen, asLevel);
				mob.tell(L("You only manage to negotiate a reduced fee of @x1 per day.",
					CMLib.beanCounter().abbreviatedPrice(CMLib.beanCounter().getCurrency(mob), actualFee)));
				return true;
			}
		}
		return false;
	}
}
