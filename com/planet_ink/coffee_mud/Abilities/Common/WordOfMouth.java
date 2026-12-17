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
import com.planet_ink.coffee_mud.Libraries.interfaces.XMLLibrary.*;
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
public class WordOfMouth extends CommonSkill implements DiseaseAffect
{
	protected static final int	MODE_SHOP		= 0;
	protected static final int	MODE_REFERRAL	= 1;
	protected static final int	MODE_INSPIRED	= 2;

	public WordOfMouth()
	{
		verb = "";
	}

	@Override
	protected String getAlmostDoneMessage()
	{
		return null;
	}

	@Override
	protected String getYouContinueMessage()
	{
		return null;
	}

	@Override
	protected String getOthersContinueMessage()
	{
		return null;
	}

	protected int				wordMode		= MODE_SHOP;
	protected String			shopkeeperName	= "";
	protected String			roomID			= "";
	protected int				startMonth		= -1;
	protected int				moveCounter		= 0;

	protected transient MOB		cachedShopkeeper = null;

	@Override
	public String ID()
	{
		return "WordOfMouth";
	}

	private final static String	localizedName	= CMLib.lang().L("Word of Mouth");

	@Override
	public String name()
	{
		return localizedName;
	}

	@Override
	public String displayText()
	{
		if(wordMode == MODE_SHOP)
			return CMLib.lang().L("(Word of Mouth)");
		if(wordMode == MODE_INSPIRED)
			return CMLib.lang().L("(Inspired)");
		if(wordMode == MODE_REFERRAL)
			return CMLib.lang().L("(Referred)");
		return "";
	}

	private static final String[]	triggerStrings	= I(new String[] { "WORDOFMOUTH" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	@Override
	public int usageType()
	{
		return Ability.USAGE_MANA;
	}

	@Override
	public int abstractQuality()
	{
		return Ability.QUALITY_BENEFICIAL_SELF;
	}

	@Override
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL | Ability.DOMAIN_INFLUENTIAL;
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
	public boolean canBeUninvoked()
	{
		return true;
	}

	@Override
	public int difficultyLevel()
	{
		return 3;
	}

	@Override
	public boolean isMalicious()
	{
		return false;
	}

	@Override
	public String getHealthConditionDesc()
	{
		return L("Word of mouth");
	}

	@Override
	public int spreadBitmap()
	{
		if(wordMode != MODE_SHOP)
			return DiseaseAffect.SPREAD_HEARING;
		return 0;
	}

	@Override
	public int abilityCode()
	{
		return spreadBitmap();
	}

	@Override
	public String miscTextFormat()
	{
		return "([XML(prompt=Word of Mouth XML/colh=XML).. ])";
	}

	@Override
	public String text()
	{
		final StringBuilder str = new StringBuilder(super.text());
		str.append("<WORDOFMOUTH>");
		str.append(CMLib.xml().convertXMLtoTag("WMODE", "" + wordMode));
		str.append(CMLib.xml().convertXMLtoTag("WSHOP", shopkeeperName));
		str.append(CMLib.xml().convertXMLtoTag("WROOM", roomID));
		str.append(CMLib.xml().convertXMLtoTag("WMONTH", "" + startMonth));
		str.append("</WORDOFMOUTH>");
		return str.toString();
	}

	@Override
	public void setMiscText(final String text)
	{
		super.setMiscText(text);
		if((text == null) || (text.length() == 0))
			return;
		final List<XMLTag> xmlV = CMLib.xml().parseAllXML(text);
		if(xmlV == null)
			return;
		final List<XMLTag> womV = CMLib.xml().getContentsFromPieces(xmlV, "WORDOFMOUTH");
		if(womV == null)
			return;
		final String modeStr = CMLib.xml().getValFromPieces(womV, "WMODE");
		if(modeStr != null)
		{
			final int m = CMath.s_int(modeStr);
			if((m >= MODE_SHOP) && (m <= MODE_INSPIRED))
				wordMode = m;
		}
		final String shopStr = CMLib.xml().getValFromPieces(womV, "WSHOP");
		if(shopStr != null)
			shopkeeperName = shopStr;
		final String roomStr = CMLib.xml().getValFromPieces(womV, "WROOM");
		if(roomStr != null)
			roomID = roomStr;
		final String monthStr = CMLib.xml().getValFromPieces(womV, "WMONTH");
		if(monthStr != null)
			startMonth = CMath.s_int(monthStr);
	}

	@Override
	public void initializeClass()
	{
		if(!uninvokeEmptiesV.contains(ID()))
			uninvokeEmptiesV.add(ID());
	}

	protected int currentMonth(final MOB mob)
	{
		final TimeClock C = (mob == null) ? CMLib.time().globalClock() : CMLib.time().homeClock(mob);
		return (C.getYear() * 12) + C.getMonth();
	}

	protected int getMonthsActive(final MOB mob)
	{
		if(startMonth < 0)
			return 0;
		final int now = currentMonth(mob);
		if(now <= startMonth)
			return 0;
		return now - startMonth;
	}

	protected int getMoveDelay(final MOB mob)
	{
		final MOB controller = ((invoker() != null) && (invoker().location() != null)) ? invoker() : mob;
		final int delay = 10 - (getXLEVELLevel(controller) / 2) - (controller.phyStats().level() / 10);
		return Math.max(2, delay);
	}

	protected MOB findShopkeeper()
	{
		if((cachedShopkeeper != null)
		&&(cachedShopkeeper.Name().equalsIgnoreCase(shopkeeperName)))
			return cachedShopkeeper;
		MOB M = CMLib.players().getPlayerAllHosts(shopkeeperName);
		if((M == null)
		&&(invoker() != null)
		&&(invoker().Name().equalsIgnoreCase(shopkeeperName)))
			M = invoker();
		cachedShopkeeper = M;
		return M;
	}

	protected boolean applyReferral(final MOB shopkeeperM, final MOB buyerM, final boolean auto, final int asLevel, final int newMode)
	{
		if((shopkeeperM == null)
		||(buyerM == null)
		||(buyerM == shopkeeperM)
		||(buyerM.location() == null)
		||(shopkeeperM.location() == null)
		||(!CMLib.flags().isAliveAwakeMobileUnbound(buyerM, true)))
			return false;
		if(buyerM.fetchEffect(ID()) != null)
			return false;
		final Room R = buyerM.location();
		final CMMsg msg = CMClass.getMsg(shopkeeperM, buyerM, this,
				CMMsg.MASK_HANDS | (auto ? CMMsg.MASK_ALWAYS : 0) | CMMsg.MASK_MALICIOUS | CMMsg.TYP_DISEASE, "");
		if(!R.okMessage(buyerM, msg))
			return false;
		R.send(buyerM, msg);
		if(msg.value() > 0)
		{
			spreadImmunity(buyerM);
			return false;
		}
		final Ability newA = maliciousAffect(shopkeeperM, buyerM, asLevel, 0, -1);
		if(!(newA instanceof WordOfMouth))
			return false;
		final WordOfMouth A = (WordOfMouth)newA;
		A.wordMode = newMode;
		A.shopkeeperName = shopkeeperM.Name();
		A.roomID = shopkeeperM.location().roomID();
		A.startMonth = startMonth;
		if(newMode == MODE_REFERRAL)
			A.moveCounter = A.getMoveDelay(buyerM);
		A.cachedShopkeeper = shopkeeperM;
		A.setProficiency(proficiency());
		return true;
	}

	@Override
	protected boolean allowedWhileMounted()
	{
		return true;
	}

	@Override
	protected boolean allowedInTheDark()
	{
		return true;
	}

	@Override
	protected boolean canBeDoneSittingDown()
	{
		return true;
	}

	@Override
	public boolean tick(final Tickable ticking, final int tickID)
	{
		if(affected instanceof MOB)
			activityRoom = ((MOB)affected).location();
		if(!super.tick(ticking, tickID))
			return false;
		if(!(affected instanceof MOB))
			return true;
		final MOB mob = (MOB)affected;
		if(wordMode == MODE_SHOP)
		{
			if(CMLib.coffeeShops().getShopKeeper(mob) == null)
			{
				unInvoke();
				return false;
			}
			return true;
		}
		if(wordMode == MODE_INSPIRED)
			return true;
		if(tickID != Tickable.TICKID_MOB)
			return true;
		final MOB shopkeeperM = findShopkeeper();
		if((shopkeeperM == null)
		||(shopkeeperM.location() == null)
		||(CMLib.coffeeShops().getShopKeeper(shopkeeperM) == null))
		{
			CMLib.tracking().stopTracking(mob);
			unInvoke();
			return false;
		}
		final Room shopR = (shopkeeperM == null) ? null : shopkeeperM.location();
		if((mob.location() == null)
		||(shopR == null)
		||(!CMLib.flags().isAliveAwakeMobileUnbound(mob, true)))
		{
			CMLib.tracking().stopTracking(mob);
			unInvoke();
			return false;
		}
		if(mob.location() == shopR)
		{
			CMLib.tracking().stopTracking(mob);
			if((shopkeeperM == null)
			||(shopkeeperM.location() == null)
			||(mob.location() != shopkeeperM.location()))
			{
				unInvoke();
				return false;
			}
			final ShopKeeper SK = CMLib.coffeeShops().getShopKeeper(shopkeeperM);
			final CoffeeShop shop = (SK == null) ? null : SK.getShop(shopkeeperM);
			if((SK == null) || (shop == null))
			{
				unInvoke();
				return false;
			}
			int save = mob.charStats().getSave(CharStats.STAT_SAVE_JUSTICE);
			save -= getMonthsActive(shopkeeperM);
			final int resistRoll = CMLib.dice().rollPercentage();
			if(resistRoll <= save)
			{
				unInvoke();
				return false;
			}
			Item bestI = null;
			double bestPrice = Double.MAX_VALUE;
			for(final Iterator<Environmental> e = shop.getStoreInventory(); e.hasNext(); )
			{
				final Environmental E = e.next();
				if((!(E instanceof Item))
				||(!CMLib.flags().canBeSeenBy(E, mob)))
					continue;
				final Cost P = CMLib.coffeeShops().sellingPrice(shopkeeperM, mob, (Item)E, SK, shop, true);
				if((P == null)
				||(P.priceD() <= 0.0))
					continue;
				final String currency = (P.currency() == null) ? "" : P.currency();
				final double money = CMLib.beanCounter().getTotalAbsoluteValue(mob, currency);
				if(money + 0.0001 < P.priceD())
					continue;
				if(P.priceD() < bestPrice)
				{
					bestPrice = P.priceD();
					bestI = (Item)E;
				}
			}
			if(bestI == null)
			{
				unInvoke();
				return false;
			}
			final double beforeD = CMLib.beanCounter().getTotalAbsoluteNativeValue(mob);
			mob.doCommand(CMParms.parse("BUY \"" + bestI.name() + "\" FROM \"" + shopkeeperM.Name() + "\""), MUDCmdProcessor.METAFLAG_FORCED);
			final double afterD = CMLib.beanCounter().getTotalAbsoluteNativeValue(mob);
			if(afterD < beforeD)
			{
				CMLib.tracking().stopTracking(mob);
				final Ability oldA = mob.fetchEffect(ID());
				if(oldA != null)
					oldA.unInvoke();
				spreadImmunity(mob);
				mob.recoverPhyStats();
			}
			else
				unInvoke();
			return false;
		}
		if(--moveCounter <= 0)
		{
			moveCounter = getMoveDelay(mob);
			CMLib.tracking().autoTrack(mob, shopR);
		}
		return true;
	}

	@Override
	public void executeMsg(final Environmental myHost, final CMMsg msg)
	{
		if((wordMode == MODE_SHOP)
		&&(affected instanceof MOB)
		&&(msg.source() instanceof MOB)
		&&(msg.source() != affected)
		&&(msg.amITarget(affected))
		&&(msg.targetMinor() == CMMsg.TYP_BUY))
		{
			final MOB shopkeeperM = (MOB)affected;
			final MOB buyerM = msg.source();
			if((buyerM != shopkeeperM)
			&&(CMLib.flags().isAliveAwakeMobileUnbound(buyerM, true)))
			{
				final Ability baseA = shopkeeperM.fetchAbility(ID());
				final int prof = (baseA != null) ? baseA.proficiency() : proficiency();
				int save = buyerM.charStats().getSave(CharStats.STAT_SAVE_JUSTICE);
				save -= getMonthsActive(shopkeeperM);
				final int chance = (int)Math.round((10.0 + (getXLEVELLevel(shopkeeperM) * 5.0) + (shopkeeperM.phyStats().level() / 4.0)) * (prof / 100.0)) - save;
				final int roll = CMLib.dice().rollPercentage();
				if((chance > 0)
				&&(roll <= chance))
					applyReferral(shopkeeperM, buyerM, true, 0, MODE_INSPIRED);
			}
		}
		else
		if((wordMode != MODE_SHOP)
		&&(affected instanceof MOB)
		&&(msg.source() == affected)
		&&(msg.sourceMinor() == CMMsg.TYP_SPEAK)
		&&(msg.target() instanceof MOB)
		&&(msg.target() != affected)
		&&(CMLib.flags().canBeHeardSpeakingBy((MOB)affected, (MOB)msg.target())))
		{
			final MOB sourceM = (MOB)affected;
			final MOB targetM = (MOB)msg.target();
			if((targetM != sourceM)
			&&(CMLib.flags().isAliveAwakeMobileUnbound(targetM, true)))
			{
				final MOB shopkeeperM = findShopkeeper();
				final int xl = (shopkeeperM != null) ? getXLEVELLevel(shopkeeperM) : getXLEVELLevel(sourceM);
				final int chance = (int)Math.round((20.0 + (xl * 5.0)) * (proficiency() / 100.0));
				if((chance > 0)
				&&(CMLib.dice().rollPercentage() <= chance))
				{
					if((shopkeeperM != null)
					&&(shopkeeperM.location() != null))
						applyReferral(shopkeeperM, targetM, true, 0, MODE_REFERRAL);
				}
			}
		}
		super.executeMsg(myHost, msg);
	}

	@Override
	public void unInvoke()
	{
		final MOB mob = (affected instanceof MOB) ? (MOB)affected : null;
		if((mob != null) && (wordMode == MODE_REFERRAL))
			CMLib.tracking().stopTracking(mob);
		super.unInvoke();
		if((mob != null)
		&&(wordMode == MODE_SHOP)
		&&(canBeUninvoked()))
			mob.tell(L("You are no longer spreading word of your business by word of mouth."));
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		if(mob.location() == null)
			return false;
		if(CMLib.coffeeShops().getShopKeeper(mob) == null)
		{
			mob.tell(L("You must be operating a shop to spread word of mouth."));
			return false;
		}
		final Ability oldA = mob.fetchEffect(ID());
		if((oldA instanceof WordOfMouth)
		&&(((WordOfMouth)oldA).wordMode != MODE_SHOP))
		{
			mob.tell(L("You are already affected by word of mouth."));
			return false;
		}
		if(!super.invoke(mob, commands, givenTarget, auto, asLevel))
			return false;
		final boolean success = proficiencyCheck(mob, 2 * getXLEVELLevel(mob), auto);
		final CMMsg msg = CMClass.getMsg(mob, mob, this, CMMsg.MSG_HANDS,
				auto ? "" : L("<S-NAME> start(s) spreading word of <S-HIS-HER> business by word of mouth."),
				auto ? "" : L("You start spreading word of your business by word of mouth."),
				auto ? "" : L("<S-NAME> start(s) spreading word of <S-HIS-HER> business by word of mouth."));
		if(success)
		{
			if(mob.location().okMessage(mob, msg))
			{
				mob.location().send(mob, msg);
				if(oldA != null)
					mob.delEffect(oldA);
				final long hourTicks = CMProps.getTicksPerMudHour();
				final int shopLevel = adjustedLevel(mob, asLevel);
				final long ticks = hourTicks * Math.max(4, 4 + (shopLevel / 4));
				final Ability newA = beneficialAffect(mob, mob, asLevel, (int)Math.min(Integer.MAX_VALUE, ticks));
				if(newA instanceof WordOfMouth)
				{
					final WordOfMouth A = (WordOfMouth)newA;
					A.wordMode = MODE_SHOP;
					A.shopkeeperName = mob.Name();
					A.roomID = mob.location().roomID();
					A.startMonth = currentMonth(mob);
					A.cachedShopkeeper = mob;
				}
				mob.recoverPhyStats();
			}
		}
		else
			return beneficialVisualFizzle(mob, null, auto ? "" : L("<S-NAME> can't get anyone interested in <S-HIS-HER> shop."));
		return success;
	}
}
